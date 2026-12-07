package pe.lendix.reports.web;

import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.lendix.payments.application.PaymentQueryService;
import pe.lendix.reports.application.ReportPdfRenderer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Read-only report endpoints; export formatting is isolated from command APIs. */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {
    private final DatabaseClient db;
    private final PaymentQueryService payments;
    private final ReportPdfRenderer pdf;

    public ReportController(DatabaseClient db, PaymentQueryService payments, ReportPdfRenderer pdf) {
        this.db = db;
        this.payments = payments;
        this.pdf = pdf;
    }

    @GetMapping(value = "/portfolio", produces = "text/csv")
    public Flux<String> portfolioCsv() {
        return db.sql("SELECT c.full_name,c.dni,l.principal,l.outstanding_principal,l.status FROM loans l JOIN customers c ON c.id=l.customer_id ORDER BY c.full_name").fetch().all()
                .map(row -> String.format("%s,%s,%s,%s,%s", row.get("full_name"), row.get("dni"), row.get("principal"), row.get("outstanding_principal"), row.get("status")))
                .startWith("cliente,dni,capital,saldo_pendiente,estado\n");
    }

    @GetMapping(value = "/customers.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> customersPdf() {
        return db.sql("SELECT full_name,dni,phone,active FROM customers ORDER BY active DESC,full_name").fetch().all().collectList()
                .map(rows -> pdf.render("Directorio de clientes", "Clientes registrados: " + rows.size(), List.of(new ReportPdfRenderer.Section("Clientes", List.of("Cliente", "DNI", "Teléfono", "Estado"), rows.stream().map(c -> List.of(String.valueOf(c.get("full_name")), String.valueOf(c.get("dni")), String.valueOf(c.get("phone")), Boolean.TRUE.equals(c.get("active")) ? "ACTIVO" : "INACTIVO")).toList()))));
    }

    @GetMapping(value = "/capital.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> capitalPdf() {
        return db.sql("SELECT contributor,amount,contribution_date,returned_amount,(amount-returned_amount) AS pending_amount FROM capital_contributions ORDER BY contribution_date DESC,created_at DESC").fetch().all().collectList()
                .map(rows -> pdf.render("Reporte de capital", "Movimientos registrados: " + rows.size(), List.of(new ReportPdfRenderer.Section("Aportes y devoluciones", List.of("Aportante", "Aporte", "Fecha", "Devuelto", "Pendiente"), rows.stream().map(c -> List.of(String.valueOf(c.get("contributor")), "S/ " + c.get("amount"), String.valueOf(c.get("contribution_date")), "S/ " + c.get("returned_amount"), "S/ " + c.get("pending_amount"))).toList()))));
    }

    @GetMapping(value = "/portfolio.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> portfolioPdf() {
        String sql = "SELECT c.full_name,c.dni,l.principal,l.total_due,l.outstanding_principal,l.status,l.term_count, COUNT(i.id) AS total_installments, COUNT(i.id) FILTER (WHERE i.status='PAID') AS paid_installments, COUNT(i.id) FILTER (WHERE i.status='PARTIAL') AS partial_installments, COUNT(i.id) FILTER (WHERE i.status IN ('PENDING','PARTIAL')) AS pending_installments FROM loans l JOIN customers c ON c.id=l.customer_id LEFT JOIN installments i ON i.loan_id=l.id GROUP BY c.full_name,c.dni,l.id ORDER BY c.full_name,l.created_at DESC";
        return db.sql(sql).fetch().all().collectList().map(rows -> pdf.render("Reporte de cartera", "Préstamos registrados: " + rows.size(), List.of(new ReportPdfRenderer.Section("Estado de préstamos", List.of("Cliente", "DNI", "Capital", "Saldo", "Pagadas", "Estado"), rows.stream().map(r -> List.of(String.valueOf(r.get("full_name")), String.valueOf(r.get("dni")), "S/ " + r.get("principal"), "S/ " + r.get("outstanding_principal"), String.valueOf(r.get("paid_installments")), String.valueOf(r.get("status")))).toList()))));
    }

    @GetMapping(value = "/payments.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> paymentsPdf() {
        return payments.findAll("").collectList().map(rows -> pdf.render("Historial de pagos", "Pagos registrados: " + rows.size(), List.of(new ReportPdfRenderer.Section("Movimientos", List.of("Fecha", "Cliente", "Importe", "Método", "Estado"), rows.stream().map(p -> List.of(String.valueOf(p.get("paid_at")), String.valueOf(p.get("full_name")), "S/ " + p.get("amount"), String.valueOf(p.get("payment_method")), p.get("reversed_at") == null ? "CONFIRMADO" : "REVERTIDO")).toList()))));
    }
}
