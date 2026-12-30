package pe.lendix.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.HashMap;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import org.springframework.http.MediaType;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import java.io.ByteArrayOutputStream;
import java.awt.Color;
import pe.lendix.notifications.WhatsAppNotificationService;
import pe.lendix.payments.application.PaymentQueryService;
import pe.lendix.loans.domain.LoanTermsCalculator;
import pe.lendix.loans.domain.LoanScheduleCalculator;
import pe.lendix.payments.domain.PaymentAllocationCalculator;
import pe.lendix.reports.application.ReportPdfRenderer;
import org.springframework.transaction.reactive.TransactionalOperator;

@RestController
@RequestMapping("/api/v1")
public class LendixApiController {
    private final DatabaseClient db;
    private final WhatsAppNotificationService whatsapp;
    private final TransactionalOperator tx;
    private final PaymentQueryService paymentQueries;
    private final LoanTermsCalculator loanTerms;
    private final LoanScheduleCalculator loanSchedule;
    private final PaymentAllocationCalculator paymentAllocation;
    private final ReportPdfRenderer reportPdf;
    public LendixApiController(DatabaseClient db, WhatsAppNotificationService whatsapp, TransactionalOperator tx,
                               PaymentQueryService paymentQueries, LoanTermsCalculator loanTerms,
                               LoanScheduleCalculator loanSchedule, PaymentAllocationCalculator paymentAllocation,
                               ReportPdfRenderer reportPdf) {
        this.db = db;
        this.whatsapp = whatsapp;
        this.tx = tx;
        this.paymentQueries = paymentQueries;
        this.loanTerms = loanTerms;
        this.loanSchedule = loanSchedule;
        this.paymentAllocation = paymentAllocation;
        this.reportPdf = reportPdf;
    }

    @PostMapping("/loans/simulate")
    public Mono<Map<String, Object>> simulateLoan(@RequestBody LoanSimulationRequest r) {
        if (r.principal() == null || r.principal().signum() <= 0 || r.interestRate() == null
                || r.interestRate().signum() < 0 || r.termCount() == null || r.termCount() < 1
                || r.termCount() > 365 || r.firstDueDate() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Condiciones de simulación inválidas"));
        }
        String ratePeriod = r.ratePeriod() == null ? "MONTHLY" : r.ratePeriod().toUpperCase();
        String frequency = r.paymentFrequency() == null ? "MONTHLY" : r.paymentFrequency().toUpperCase();
        var terms = loanTerms.calculate(r.principal(), r.interestRate(), ratePeriod, r.termCount(), frequency);
        var schedule = loanSchedule.calculate(r.principal(), terms.interestPerInstallment(), ratePeriod,
                r.termCount(), r.firstDueDate(), frequency);
        List<Map<String, Object>> installments = schedule.stream().map(item -> Map.<String, Object>of(
                "number", item.number(),
                "dueDate", item.dueDate(),
                "principal", item.principalDue(),
                "interest", item.interestDue(),
                "amount", item.amountDue())).toList();
        BigDecimal installmentAmount = installments.isEmpty() ? BigDecimal.ZERO : (BigDecimal) installments.get(0).get("amount");
        return Mono.just(Map.of(
                "totalInterest", terms.totalInterest(),
                "totalDue", terms.totalDue(),
                "installmentAmount", installmentAmount,
                "installments", installments));
    }

    @PostMapping("/loans")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String,Object>> createLoan(@Valid @RequestBody LoanRequest r) {
        if (r.customerId() == null || r.principal() == null || r.principal().signum() <= 0 || r.interestRate() == null || r.termCount() == null || r.termCount() < 1 || r.termCount() > 365)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Condiciones del préstamo inválidas"));
        Mono<Boolean> ownerCheck = r.interestRate().signum() != 0 ? Mono.just(true) : db.sql("SELECT lower(regexp_replace(trim(full_name), '\\s+', ' ', 'g')) AS name FROM customers WHERE id=:id").bind("id", r.customerId()).fetch().one().map(row -> {
            String name = String.valueOf(row.get("name"));
            return name.equals("victor torreblanca") || name.equals("marcos eduardo torreblanca franco");
        }).defaultIfEmpty(false);
        return ownerCheck.flatMap(ownerAllowed -> {
        if (!ownerAllowed) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Los préstamos sin intereses solo están disponibles para Victor Torreblanca y Marcos Eduardo Torreblanca Franco"));
        String ratePeriod = r.ratePeriod() == null ? "MONTHLY" : r.ratePeriod();
        String frequency = r.paymentFrequency() == null ? "MONTHLY" : r.paymentFrequency();
        LocalDate disbursement = r.disbursementDate() == null ? LocalDate.now() : r.disbursementDate();
        if (r.firstDueDate() == null) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica la primera fecha de pago"));
        var terms = loanTerms.calculate(r.principal(), r.interestRate(), ratePeriod, r.termCount(), frequency);
        BigDecimal interest = terms.interestPerInstallment();
        BigDecimal total = terms.totalDue();
        String requestKey = r.requestId() == null || r.requestId().isBlank() ? UUID.randomUUID().toString() : r.requestId();
        return db.sql("SELECT * FROM loans WHERE idempotency_key=:key").bind("key", requestKey).fetch().one()
                .switchIfEmpty(db.sql("INSERT INTO loans(customer_id,principal,interest_rate,rate_period,term_count,payment_frequency,disbursement_date,first_due_date,total_due,outstanding_principal,notes,idempotency_key) VALUES(:customer,:principal,:rate,:period,:terms,:frequency,:disbursement,:firstDue,:total,:principal,:notes,:key) RETURNING *")
                .bind("customer", r.customerId()).bind("principal", r.principal()).bind("rate", r.interestRate()).bind("period", ratePeriod).bind("terms", r.termCount()).bind("frequency", frequency).bind("disbursement", disbursement).bind("firstDue", r.firstDueDate()).bind("total", total).bind("notes", r.notes() == null ? "" : r.notes()).bind("key", requestKey).fetch().one())
                .flatMap(loan -> db.sql("SELECT COUNT(*) AS total FROM installments WHERE loan_id=:loan").bind("loan", loan.get("id")).fetch().one().flatMap(existing -> {
                    Number count = (Number) existing.get("total");
                    if (count != null && count.longValue() > 0) return Mono.just(loan);
                    return createInstallments(loan, r, interest).then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('CREATE','LOAN',:id,:details)").bind("id", loan.get("id")).bind("details", "Préstamo creado").fetch().rowsUpdated()).thenReturn(loan);
                }));
        });
    }

    private Mono<Void> createInstallments(Map<String,Object> loan, LoanRequest r, BigDecimal interest) {
        var schedule = loanSchedule.calculate(r.principal(), interest, r.ratePeriod(), r.termCount(), r.firstDueDate(), r.paymentFrequency());
        return Flux.fromIterable(schedule).concatMap(item -> {
            return db.sql("INSERT INTO installments(loan_id,installment_number,due_date,principal_due,interest_due,amount_due) VALUES(:loan,:n,:due,:principal,:interest,:amount)")
                    .bind("loan", loan.get("id")).bind("n", item.number()).bind("due", item.dueDate()).bind("principal", item.principalDue()).bind("interest", item.interestDue()).bind("amount", item.amountDue()).fetch().rowsUpdated();
        }).then();
    }
    @PutMapping("/loans/{id}")
    public Mono<Map<String,Object>> editLoan(@PathVariable UUID id, @Valid @RequestBody LoanEditRequest r) {
        if (r.principal() == null || r.principal().signum() <= 0 || r.interestRate() == null || r.termCount() == null || r.termCount() < 1 || r.termCount() > 365 || r.firstDueDate() == null)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Los datos del préstamo no son válidos"));
        String frequency = r.paymentFrequency() == null ? "MONTHLY" : r.paymentFrequency().toUpperCase();
        String ratePeriod = r.ratePeriod() == null ? "MONTHLY" : r.ratePeriod();
        var terms = loanTerms.calculate(r.principal(), r.interestRate(), ratePeriod, r.termCount(), frequency);
        BigDecimal interest = terms.interestPerInstallment();
        BigDecimal total = terms.totalDue();
        Mono<Map<String,Object>> flow = db.sql("SELECT id FROM loans WHERE id=:id AND status IN ('ACTIVE','OVERDUE')").bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El préstamo no existe o ya está cerrado")))
                .flatMap(existing -> db.sql("SELECT COUNT(*) AS paid FROM installments WHERE loan_id=:id AND amount_paid>0").bind("id", id).fetch().one()
                        .flatMap(count -> ((Number) count.get("paid")).longValue() > 0
                                ? Mono.<Map<String,Object>>error(new ResponseStatusException(HttpStatus.CONFLICT, "No se puede editar un préstamo que ya tiene pagos"))
                                : db.sql("UPDATE loans SET principal=:principal,interest_rate=:rate,rate_period=:period,term_count=:terms,payment_frequency=:frequency,first_due_date=:firstDue,total_due=:total,outstanding_principal=:principal,notes=:notes,updated_at=now(),version=version+1 WHERE id=:id").bind("principal", r.principal()).bind("rate", r.interestRate()).bind("period", ratePeriod).bind("terms", r.termCount()).bind("frequency", frequency).bind("firstDue", r.firstDueDate()).bind("total", total).bind("notes", r.notes() == null ? "" : r.notes()).bind("id", id).fetch().rowsUpdated().then(db.sql("DELETE FROM installments WHERE loan_id=:id").bind("id", id).fetch().rowsUpdated()).then(createInstallments(Map.of("id", id), new LoanRequest(null, r.principal(), r.interestRate(), ratePeriod, r.termCount(), frequency, null, r.firstDueDate(), r.notes(), null), interest)).then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('UPDATE','LOAN',:id,:details)").bind("id", id).bind("details", "Préstamo editado: " + r.termCount() + " cuotas " + frequency).fetch().rowsUpdated()).then(db.sql("SELECT l.id,c.full_name,l.principal,l.interest_rate,l.rate_period,l.term_count,l.payment_frequency,l.total_due,l.outstanding_principal,l.status FROM loans l JOIN customers c ON c.id=l.customer_id WHERE l.id=:id").bind("id", id).fetch().one())));
        return tx.transactional(flow);
    }

    @PostMapping("/loans/{id}/increase-principal")
    public Mono<Map<String,Object>> increasePrincipal(@PathVariable UUID id, @Valid @RequestBody IncreasePrincipalRequest r) {
        if (r.amount() == null || r.amount().signum() <= 0 || r.amount().stripTrailingZeros().scale() > 0)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El aumento debe ser un monto entero positivo"));

        Mono<Map<String,Object>> flow = db.sql("SELECT * FROM loans WHERE id=:id AND status IN ('ACTIVE','OVERDUE') FOR UPDATE")
                .bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El préstamo no existe o ya está cerrado")))
                .flatMap(loan -> db.sql("SELECT * FROM installments WHERE loan_id=:id ORDER BY installment_number FOR UPDATE")
                        .bind("id", id).fetch().all().collectList()
                        .flatMap(items -> {
                            if (items.isEmpty()) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "El préstamo no tiene cronograma"));
                            BigDecimal oldPrincipal = (BigDecimal) loan.get("principal");
                            BigDecimal newPrincipal = oldPrincipal.add(r.amount());
                            BigDecimal rate = (BigDecimal) loan.get("interest_rate");
                            Integer terms = ((Number) loan.get("term_count")).intValue();
                            String frequency = String.valueOf(loan.get("payment_frequency"));
                            String ratePeriod = String.valueOf(loan.get("rate_period"));
                            BigDecimal newTotal = loanTerms.calculate(newPrincipal, rate, ratePeriod, terms, frequency).totalDue();
                            BigDecimal totalPaid = items.stream().map(i -> (BigDecimal) i.get("amount_paid")).reduce(BigDecimal.ZERO, BigDecimal::add);
                            BigDecimal principalPaid = items.stream().map(i -> (BigDecimal) i.get("principal_paid")).reduce(BigDecimal.ZERO, BigDecimal::add);
                            BigDecimal newOutstandingPrincipal = ((BigDecimal) loan.get("outstanding_principal")).add(r.amount());
                            BigDecimal remainingPrincipal = newOutstandingPrincipal.max(BigDecimal.ZERO);
                            BigDecimal remainingTotal = newTotal.subtract(totalPaid).max(BigDecimal.ZERO);
                            BigDecimal remainingInterest = remainingTotal.subtract(remainingPrincipal).max(BigDecimal.ZERO);
                            List<Map<String,Object>> pending = items.stream().filter(i -> !"PAID".equals(String.valueOf(i.get("status")))).toList();
                            if (pending.isEmpty()) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "El préstamo no tiene cuotas pendientes"));
                            return db.sql("UPDATE loans SET principal=:principal,total_due=:total,outstanding_principal=:outstanding,updated_at=now(),version=version+1 WHERE id=:id")
                                    .bind("principal", newPrincipal).bind("total", newTotal).bind("outstanding", newOutstandingPrincipal).bind("id", id).fetch().rowsUpdated()
                                    .then(recalculatePendingInstallments(pending, remainingPrincipal, remainingInterest, remainingTotal))
                                    .then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('UPDATE','LOAN',:id,:details)").bind("id", id).bind("details", "Capital aumentado en S/ " + r.amount() + "; nuevo capital S/ " + newPrincipal).fetch().rowsUpdated())
                                    .then(db.sql("SELECT l.id,c.full_name,l.principal,l.interest_rate,l.rate_period,l.term_count,l.payment_frequency,l.first_due_date,l.total_due,l.outstanding_principal,l.status FROM loans l JOIN customers c ON c.id=l.customer_id WHERE l.id=:id").bind("id", id).fetch().one());
                        }));
        return tx.transactional(flow);
    }

    private Mono<Void> recalculatePendingInstallments(List<Map<String,Object>> pending, BigDecimal principal, BigDecimal interest, BigDecimal total) {
        int count = pending.size();
        BigDecimal principalBase = principal.divide(BigDecimal.valueOf(count), 0, java.math.RoundingMode.DOWN);
        BigDecimal interestBase = interest.divide(BigDecimal.valueOf(count), 0, java.math.RoundingMode.DOWN);
        BigDecimal totalBase = total.divide(BigDecimal.valueOf(count), 0, java.math.RoundingMode.DOWN);
        BigDecimal principalRemainder = principal.subtract(principalBase.multiply(BigDecimal.valueOf(count)));
        BigDecimal interestRemainder = interest.subtract(interestBase.multiply(BigDecimal.valueOf(count)));
        BigDecimal totalRemainder = total.subtract(totalBase.multiply(BigDecimal.valueOf(count)));
        return Flux.range(0, count).concatMap(index -> {
            Map<String,Object> item = pending.get(index);
            boolean last = index == count - 1;
            BigDecimal principalDue = ((BigDecimal) item.get("principal_paid")).add(principalBase).add(last ? principalRemainder : BigDecimal.ZERO);
            BigDecimal interestDue = ((BigDecimal) item.get("interest_paid")).add(interestBase).add(last ? interestRemainder : BigDecimal.ZERO);
            BigDecimal amountDue = ((BigDecimal) item.get("amount_paid")).add(totalBase).add(last ? totalRemainder : BigDecimal.ZERO);
            return db.sql("UPDATE installments SET principal_due=:principal,interest_due=:interest,amount_due=:amount,status=CASE WHEN amount_paid>=:amount THEN 'PAID' WHEN amount_paid>0 THEN 'PARTIAL' ELSE 'PENDING' END WHERE id=:id")
                    .bind("principal", principalDue).bind("interest", interestDue).bind("amount", amountDue).bind("id", item.get("id")).fetch().rowsUpdated();
        }).then();
    }

    @PutMapping("/payments/{id}/date")
    public Mono<Map<String,Object>> correctPaymentDate(@PathVariable UUID id, @Valid @RequestBody PaymentDateRequest request) {
        if (request.paidAt() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica la fecha efectiva del pago"));
        }
        Mono<Map<String,Object>> flow = db.sql("SELECT id,paid_at FROM payments WHERE id=:id AND reversed_at IS NULL FOR UPDATE")
                .bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El pago no existe o ya fue revertido")))
                .flatMap(previous -> db.sql("UPDATE payments SET paid_at=:paidAt WHERE id=:id RETURNING id,paid_at")
                        .bind("paidAt", request.paidAt()).bind("id", id).fetch().one()
                        .flatMap(updated -> db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('UPDATE','PAYMENT',:id,:details)")
                                .bind("id", id)
                                .bind("details", "Fecha corregida de " + previous.get("paid_at") + " a " + request.paidAt())
                                .fetch().rowsUpdated().thenReturn(updated)));
        return tx.transactional(flow);
    }

    @PutMapping("/payments/{id}/method")
    public Mono<Map<String,Object>> correctPaymentMethod(@PathVariable UUID id, @Valid @RequestBody PaymentMethodRequest request) {
        String method = request.paymentMethod() == null ? "" : request.paymentMethod().trim().toUpperCase();
        if (!Set.of("CASH", "YAPE", "PLIN", "TRANSFER").contains(method)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medio de pago no válido"));
        }
        Mono<Map<String,Object>> flow = db.sql("SELECT id,payment_method FROM payments WHERE id=:id AND reversed_at IS NULL FOR UPDATE")
                .bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El pago no existe o ya fue revertido")))
                .flatMap(previous -> db.sql("UPDATE payments SET payment_method=:method WHERE id=:id RETURNING id,payment_method")
                        .bind("method", method).bind("id", id).fetch().one()
                        .flatMap(updated -> db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('UPDATE','PAYMENT',:id,:details)")
                                .bind("id", id)
                                .bind("details", "Medio de pago corregido de " + previous.get("payment_method") + " a " + method)
                                .fetch().rowsUpdated().thenReturn(updated)));
        return tx.transactional(flow);
    }

    @PostMapping("/payments/{id}/reverse")
    public Mono<Map<String,Object>> reversePayment(@PathVariable UUID id, @Valid @RequestBody ReversePaymentRequest request) {
        String reason = request.reason() == null || request.reason().isBlank() ? "Corrección autorizada" : request.reason().trim();
        Mono<Map<String,Object>> flow = db.sql("SELECT * FROM payments WHERE id=:id AND reversed_at IS NULL FOR UPDATE").bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El pago no existe o ya fue revertido")))
                .flatMap(payment -> db.sql("SELECT * FROM payment_allocations WHERE payment_id=:payment ORDER BY created_at").bind("payment", id).fetch().all().collectList()
                    .flatMap(allocations -> Flux.fromIterable(allocations).concatMap(a -> db.sql("UPDATE installments SET amount_paid=GREATEST(0,amount_paid-:amount),principal_paid=GREATEST(0,principal_paid-:principal),interest_paid=GREATEST(0,interest_paid-:interest),status=CASE WHEN amount_paid-:amount<=0 THEN 'PENDING' ELSE 'PARTIAL' END WHERE id=:installment")
                            .bind("amount", a.get("amount")).bind("principal", a.get("principal_paid")).bind("interest", a.get("interest_paid")).bind("installment", a.get("installment_id")).fetch().rowsUpdated()).then()
                        .then(db.sql("UPDATE payments SET reversed_at=now(),reversal_reason=:reason WHERE id=:id").bind("reason", reason).bind("id", id).fetch().rowsUpdated())
                        .then(db.sql("UPDATE loans SET outstanding_principal=outstanding_principal+:principal,status='ACTIVE',updated_at=now(),version=version+1 WHERE id=:loan").bind("principal", payment.get("principal_paid")).bind("loan", payment.get("loan_id")).fetch().rowsUpdated())
                        .then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('REVERSE','PAYMENT',:id,:details)").bind("id", id).bind("details", reason).fetch().rowsUpdated())
                        .thenReturn(Map.of("id", id, "status", "REVERSED", "reason", reason))));
        return tx.transactional(flow);
    }

    @GetMapping("/notifications/upcoming")
    public Flux<Map<String,Object>> upcomingNotifications() { return db.sql("SELECT i.id,i.installment_number,i.due_date,i.amount_due,i.amount_paid,c.full_name,c.phone,l.id AS loan_id,CASE WHEN i.due_date<CURRENT_DATE THEN 'OVERDUE' ELSE 'UPCOMING' END AS alert_type FROM installments i JOIN loans l ON l.id=i.loan_id JOIN customers c ON c.id=l.customer_id WHERE l.status IN ('ACTIVE','OVERDUE') AND i.status IN ('PENDING','PARTIAL') AND i.due_date<=CURRENT_DATE+1 ORDER BY i.due_date,c.full_name").fetch().all(); }

    @PostMapping("/notifications/prepare-daily")
    public Mono<Map<String,Object>> prepareDailyNotifications() {
        String message = "Recordatorio Lendix: la cuota de {{full_name}} vence mañana por S/ {{amount}}.";
        return db.sql("INSERT INTO notifications(channel,recipient,message,reference_id,kind) SELECT 'IN_APP',c.phone,:message,i.id,'PAYMENT_REMINDER' FROM installments i JOIN loans l ON l.id=i.loan_id JOIN customers c ON c.id=l.customer_id WHERE l.status IN ('ACTIVE','OVERDUE') AND i.status IN ('PENDING','PARTIAL') AND i.due_date=CURRENT_DATE+1 ON CONFLICT DO NOTHING")
                .bind("message", message).fetch().rowsUpdated().map(count -> Map.of("created", count, "date", LocalDate.now()));
    }

    @GetMapping("/loans/{id}/early-settlement")
    public Mono<Map<String,Object>> earlySettlement(@PathVariable UUID id) { return db.sql("SELECT id,outstanding_principal,interest_rate FROM loans WHERE id=:id").bind("id",id).fetch().one().map(l -> { BigDecimal principal=(BigDecimal)l.get("outstanding_principal"); BigDecimal rate=(BigDecimal)l.get("interest_rate"); BigDecimal interest=principal.multiply(rate).divide(BigDecimal.valueOf(100)); return Map.of("loanId",id,"principal",principal,"estimatedInterest",interest,"estimatedTotal",principal.add(interest)); }); }

    @PostMapping("/loans/{id}/early-settlement")
    public Mono<Map<String,Object>> settleLoan(@PathVariable UUID id) {
        return db.sql("UPDATE loans SET outstanding_principal=0,status='PAID',updated_at=now() WHERE id=:id AND status IN ('ACTIVE','OVERDUE') RETURNING id,status,outstanding_principal")
                .bind("id",id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"El préstamo ya está cerrado o no existe")))
                .flatMap(updated -> db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('CLOSE','LOAN',:id,:details)")
                        .bind("id", id).bind("details", "Préstamo liquidado anticipadamente").fetch().rowsUpdated().thenReturn(updated));
    }

    @PostMapping("/loans/{id}/cancel")
    public Mono<Map<String,Object>> cancelLoan(@PathVariable UUID id) {
        return db.sql("UPDATE loans SET status='CANCELLED',updated_at=now() WHERE id=:id AND status IN ('ACTIVE','OVERDUE') RETURNING id,status,outstanding_principal")
                .bind("id",id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"El préstamo ya está cerrado o no existe")))
                .flatMap(updated -> db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('CANCEL','LOAN',:id,:details)")
                        .bind("id", id).bind("details", "Préstamo cancelado").fetch().rowsUpdated().thenReturn(updated));
    }

    @PostMapping("/loans/{id}/renew")
    public Mono<Map<String,Object>> renew(@PathVariable UUID id, @Valid @RequestBody RenewalRequest r) { return db.sql("INSERT INTO loan_events(loan_id,event_type,previous_due_date,new_due_date,charge,notes) SELECT id,'RENEWAL',first_due_date,:newDate,:charge,:notes FROM loans WHERE id=:id RETURNING *").bind("id",id).bind("newDate",r.newDueDate()).bind("charge",r.charge()==null?BigDecimal.ZERO:r.charge()).bind("notes",r.notes()).fetch().one().flatMap(event -> db.sql("UPDATE loans SET status='ACTIVE', first_due_date=:newDate, updated_at=now() WHERE id=:id").bind("id",id).bind("newDate",r.newDueDate()).fetch().rowsUpdated().thenReturn(event)); }

    @GetMapping("/capital-contributions")
    public Flux<Map<String,Object>> capitalContributions() {
        return db.sql("SELECT id,contributor,amount,contribution_date,returned_amount,(amount-returned_amount) AS pending_amount,notes,created_at FROM capital_contributions ORDER BY contribution_date DESC,created_at DESC").fetch().all();
    }

    @GetMapping("/capital-contributions/summary")
    public Flux<Map<String,Object>> capitalContributionSummary() {
        return db.sql("""
                SELECT contributor,COALESCE(SUM(contributed),0) AS contributed,
                       COALESCE(SUM(returned),0) AS returned,COALESCE(SUM(pending),0) AS pending
                FROM (
                    SELECT CASE WHEN contributor='HERMANO' THEN 'MARCOS' ELSE contributor END AS contributor,
                           amount AS contributed, returned_amount AS returned, amount-returned_amount AS pending
                    FROM capital_contributions
                    WHERE contributor <> 'GENERAL'
                    UNION ALL
                    SELECT 'GENERAL', total_capital, 0, total_capital FROM capital_settings WHERE id=TRUE
                ) normalized
                GROUP BY contributor ORDER BY CASE contributor WHEN 'GENERAL' THEN 1 WHEN 'VICTOR' THEN 2 WHEN 'MARCOS' THEN 3 ELSE 4 END
                """).fetch().all();
    }

    @PostMapping("/capital-contributions")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String,Object>> createCapitalContribution(@Valid @RequestBody CapitalContributionRequest request) {
        if (request.contributor() == null || !List.of("GENERAL", "VICTOR", "MARCOS", "HERMANO").contains(request.contributor().toUpperCase()))
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un tipo de capital válido"));
        if (request.amount() == null || request.amount().signum() <= 0 || request.amount().scale() > 2)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El aporte debe ser un monto positivo"));
        return tx.transactional(db.sql("INSERT INTO capital_contributions(contributor,amount,contribution_date,notes) VALUES(:contributor,:amount,:date,:notes) RETURNING id,contributor,amount,contribution_date,returned_amount,(amount-returned_amount) AS pending_amount,notes")
                .bind("contributor", request.contributor().equalsIgnoreCase("HERMANO") ? "MARCOS" : request.contributor().toUpperCase())
                .bind("amount", request.amount())
                .bind("date", request.contributionDate() == null ? LocalDate.now() : request.contributionDate())
                .bind("notes", request.notes() == null ? "" : request.notes().trim())
                .fetch().one()
                .flatMap(saved -> db.sql("UPDATE capital_settings SET total_capital=total_capital+:amount,updated_at=now() WHERE id=TRUE")
                        .bind("amount", request.amount()).fetch().rowsUpdated().thenReturn(saved)));
    }

    @PostMapping("/capital-contributions/{id}/return")
    public Mono<Map<String,Object>> registerCapitalReturn(@PathVariable UUID id, @Valid @RequestBody CapitalReturnRequest request) {
        if (request.amount() == null || request.amount().signum() <= 0 || request.amount().scale() > 2)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "La devolución debe ser un monto positivo"));
        return tx.transactional(db.sql("UPDATE capital_contributions SET returned_amount=returned_amount+:amount,updated_at=now() WHERE id=:id AND returned_amount+:amount<=amount RETURNING id,contributor,amount,contribution_date,returned_amount,(amount-returned_amount) AS pending_amount,notes")
                .bind("id", id).bind("amount", request.amount()).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "La devolución supera el saldo pendiente o el aporte no existe")))
                .flatMap(saved -> db.sql("UPDATE capital_settings SET total_capital=GREATEST(0,total_capital-:amount),updated_at=now() WHERE id=TRUE")
                        .bind("amount", request.amount()).fetch().rowsUpdated().thenReturn(saved)));
    }

    @GetMapping(value="/loans/{id}/receipt", produces=MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> receipt(@PathVariable UUID id) { return db.sql("SELECT l.id,c.full_name,c.dni,l.principal,l.total_due,l.outstanding_principal,l.status FROM loans l JOIN customers c ON c.id=l.customer_id WHERE l.id=:id").bind("id",id).fetch().one().switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"Préstamo no encontrado"))).map(this::pdf); }

    @GetMapping(value="/loans/{id}/report.pdf", produces=MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> loanReport(@PathVariable UUID id) {
        Mono<Map<String,Object>> loan = db.sql("SELECT l.id,c.full_name,c.dni,l.principal,l.total_due,l.outstanding_principal,l.status,l.term_count FROM loans l JOIN customers c ON c.id=l.customer_id WHERE l.id=:id").bind("id",id).fetch().one();
        Mono<java.util.List<Map<String,Object>>> installments = db.sql("SELECT installment_number,due_date,amount_due,amount_paid,status FROM installments WHERE loan_id=:id ORDER BY installment_number").bind("id",id).fetch().all().collectList();
        Mono<java.util.List<Map<String,Object>>> payments = db.sql("SELECT paid_at,amount,payment_method,notes FROM payments WHERE loan_id=:id ORDER BY paid_at,created_at").bind("id",id).fetch().all().collectList();
        return Mono.zip(loan, installments, payments).map(t -> loanReportBytes(t.getT1(), t.getT2(), t.getT3())).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"Préstamo no encontrado")));
    }

    @GetMapping(value="/loans/{id}/schedule.pdf", produces=MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> loanSchedule(@PathVariable UUID id) {
        Mono<Map<String,Object>> loan = db.sql("SELECT c.full_name,c.dni,l.principal,l.total_due,l.outstanding_principal,l.status,l.payment_frequency FROM loans l JOIN customers c ON c.id=l.customer_id WHERE l.id=:id").bind("id", id).fetch().one();
        Mono<List<Map<String,Object>>> installments = db.sql("SELECT installment_number,due_date,amount_due,amount_paid,status FROM installments WHERE loan_id=:id ORDER BY installment_number").bind("id", id).fetch().all().collectList();
        return Mono.zip(loan, installments).map(t -> schedulePdfBytes(t.getT1(), t.getT2())).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Préstamo no encontrado")));
    }

    private byte[] schedulePdfBytes(Map<String,Object> loan, List<Map<String,Object>> installments) {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(); doc.addPage(page);
            try (var cs = new PDPageContentStream(doc, page)) {
                var bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
                var regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                cs.setNonStrokingColor(new Color(25, 22, 52)); cs.addRect(0, 700, 612, 92); cs.fill();
                cs.setNonStrokingColor(new Color(53, 199, 151)); cs.addRect(42, 728, 34, 34); cs.fill();
                cs.beginText(); cs.setNonStrokingColor(Color.WHITE); cs.setFont(bold, 22); cs.newLineAtOffset(53, 738); cs.showText("L"); cs.endText();
                cs.beginText(); cs.setFont(bold, 22); cs.newLineAtOffset(88, 744); cs.showText("LENDIX"); cs.setFont(regular, 10); cs.newLineAtOffset(0, -18); cs.showText("Cronograma de pagos"); cs.endText();
                cs.beginText(); cs.setNonStrokingColor(new Color(25, 22, 52)); cs.setFont(bold, 17); cs.newLineAtOffset(42, 660); cs.showText(cleanPdf(String.valueOf(loan.get("full_name")))); cs.setFont(regular, 10); cs.newLineAtOffset(0, -18); cs.showText("DNI: " + cleanPdf(String.valueOf(loan.get("dni")))); cs.endText();
                cs.setNonStrokingColor(new Color(239, 247, 244)); cs.addRect(42, 570, 528, 48); cs.fill();
                cs.beginText(); cs.setNonStrokingColor(new Color(25, 22, 52)); cs.setFont(bold, 10); cs.newLineAtOffset(56, 598); cs.showText("MONTO PRESTADO"); cs.newLineAtOffset(190, 0); cs.showText("TOTAL A PAGAR"); cs.newLineAtOffset(170, 0); cs.showText("SALDO ACTUAL"); cs.setFont(regular, 12); cs.newLineAtOffset(-360, -19); cs.showText("S/ " + loan.get("principal")); cs.newLineAtOffset(190, 0); cs.showText("S/ " + loan.get("total_due")); cs.newLineAtOffset(170, 0); cs.showText("S/ " + loan.get("outstanding_principal")); cs.endText();
                float y = 535; cs.setNonStrokingColor(new Color(110, 116, 140)); cs.setFont(bold, 9); cs.beginText(); cs.newLineAtOffset(48, y); cs.showText("CUOTA"); cs.newLineAtOffset(68, 0); cs.showText("VENCIMIENTO"); cs.newLineAtOffset(122, 0); cs.showText("IMPORTE"); cs.newLineAtOffset(92, 0); cs.showText("PAGADO"); cs.newLineAtOffset(92, 0); cs.showText("PENDIENTE"); cs.newLineAtOffset(92, 0); cs.showText("ESTADO"); cs.endText();
                y -= 18;
                for (var i : installments) {
                    BigDecimal due = (BigDecimal)i.get("amount_due"); BigDecimal paid = i.get("amount_paid") == null ? BigDecimal.ZERO : (BigDecimal)i.get("amount_paid"); BigDecimal pending = due.subtract(paid).max(BigDecimal.ZERO);
                    cs.setStrokingColor(new Color(231,233,241)); cs.moveTo(42, y + 12); cs.lineTo(570, y + 12); cs.stroke();
                    cs.beginText(); cs.setNonStrokingColor(new Color(25,22,52)); cs.setFont(regular, 9); cs.newLineAtOffset(48, y - 2); cs.showText(String.valueOf(i.get("installment_number"))); cs.newLineAtOffset(68, 0); cs.showText(String.valueOf(i.get("due_date"))); cs.newLineAtOffset(122, 0); cs.showText("S/ " + due); cs.newLineAtOffset(92, 0); cs.showText("S/ " + paid); cs.newLineAtOffset(92, 0); cs.showText("S/ " + pending); cs.newLineAtOffset(92, 0); cs.showText(cleanPdf(String.valueOf(i.get("status")))); cs.endText(); y -= 28;
                }
                cs.setNonStrokingColor(new Color(25,22,52)); cs.addRect(42, 47, 528, 38); cs.fill(); cs.beginText(); cs.setNonStrokingColor(Color.WHITE); cs.setFont(bold, 9); cs.newLineAtOffset(56, 69); cs.showText("MÉTODOS DE PAGO"); cs.setFont(regular, 9); cs.newLineAtOffset(108, 0); cs.showText("Yape / Plin: 930 574 584 · Victor Torreblanca"); cs.endText();
            }
            doc.save(out); return out.toByteArray();
        } catch (Exception e) { throw new IllegalStateException("No se pudo generar el cronograma", e); }
    }

    @GetMapping(value="/reports/customers/{id}.pdf", produces=MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> customerReport(@PathVariable UUID id) {
        Mono<Map<String,Object>> customer = db.sql("SELECT c.id,c.full_name,c.dni,c.phone,c.email, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID'),0) AS paid_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status IN ('PENDING','PARTIAL')),0) AS pending_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) > i.due_date),0) AS late_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) = i.due_date),0) AS on_time_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) < i.due_date),0) AS early_installments "
                + "FROM customers c WHERE c.id=:id").bind("id", id).fetch().one();
        Mono<List<Map<String,Object>>> loans = db.sql("SELECT id,principal,total_due,outstanding_principal,status,term_count FROM loans WHERE customer_id=:id ORDER BY created_at DESC").bind("id", id).fetch().all().collectList();
        Mono<List<Map<String,Object>>> payments = paymentQueries.findAll(id.toString()).collectList();
        return Mono.zip(customer, loans, payments).map(t -> {
            var c = t.getT1();
            int paid = ((Number) c.get("paid_installments")).intValue();
            int late = ((Number) c.get("late_installments")).intValue();
            int onTime = ((Number) c.get("on_time_installments")).intValue();
            int early = ((Number) c.get("early_installments")).intValue();
            int score = paid == 0 ? 600 : Math.max(300, Math.min(850, Math.round(600 + early * 30 - late * 80)));
            String risk = score >= 750 ? "RIESGO BAJO" : score >= 600 ? "RIESGO MEDIO" : "RIESGO ALTO";
            var summary = List.of(List.of("Cliente", String.valueOf(c.get("full_name"))), List.of("DNI", String.valueOf(c.get("dni"))), List.of("Teléfono", String.valueOf(c.get("phone"))), List.of("Score", score + " puntos"), List.of("Riesgo", risk), List.of("Pagos adelantados", String.valueOf(early)), List.of("Pagos puntuales", String.valueOf(onTime)), List.of("Retrasos", String.valueOf(late)), List.of("Cuotas pendientes", String.valueOf(c.get("pending_installments"))));
            var loanRows = t.getT2().stream().map(l -> List.of("S/ " + l.get("principal"), "S/ " + l.get("total_due"), "S/ " + l.get("outstanding_principal"), String.valueOf(l.get("status")))).toList();
            var paymentRows = t.getT3().stream().map(p -> List.of(String.valueOf(p.get("paid_at")), "S/ " + p.get("amount"), String.valueOf(p.get("payment_method")), p.get("reversed_at") == null ? "CONFIRMADO" : "REVERTIDO")).toList();
            return reportPdf.render("Reporte crediticio del cliente", "Evaluación interna basada en el historial registrado", List.of(new ReportPdfRenderer.Section("Perfil y riesgo", List.of("Indicador", "Valor"), summary), new ReportPdfRenderer.Section("Préstamos", List.of("Capital", "Total", "Saldo", "Estado"), loanRows), new ReportPdfRenderer.Section("Pagos", List.of("Fecha", "Importe", "Método", "Estado"), paymentRows)));
        }).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"Cliente no encontrado")));
    }

    @GetMapping(value="/payments/{id}/receipt", produces=MediaType.APPLICATION_PDF_VALUE)
    public Mono<byte[]> paymentReceipt(@PathVariable UUID id) { return db.sql("SELECT p.id,p.amount,p.paid_at,p.created_at,p.payment_method,c.full_name,c.dni,l.id AS loan_id FROM payments p JOIN loans l ON l.id=p.loan_id JOIN customers c ON c.id=l.customer_id WHERE p.id=:id").bind("id", id).fetch().one().switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"Pago no encontrado"))).map(this::paymentPdf); }

    @PostMapping("/notifications/whatsapp")
    public Mono<Map<String,Object>> queueWhatsapp(@Valid @RequestBody NotificationRequest r) { var spec=db.sql("INSERT INTO notifications(channel,recipient,message,reference_id) VALUES('WHATSAPP',:recipient,:message,:reference) RETURNING *").bind("recipient",r.recipient()).bind("message",r.message()); spec=r.referenceId()==null?spec.bindNull("reference",UUID.class):spec.bind("reference",r.referenceId()); return spec.fetch().one(); }

    @PostMapping("/notifications/whatsapp/{id}/send")
    public Mono<Map<String,Object>> sendWhatsapp(@PathVariable UUID id) { return db.sql("SELECT id,recipient,message FROM notifications WHERE id=:id").bind("id",id).fetch().one().switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"Notificación no encontrada"))).flatMap(n -> whatsapp.send(id,(String)n.get("recipient"),(String)n.get("message"))); }

    private byte[] pdf(Map<String,Object> row) { return reportPdf.render("Comprobante de préstamo", "Resumen de la operación", List.of(new ReportPdfRenderer.Section("Detalle", List.of("Concepto", "Valor"), List.of(List.of("Cliente", String.valueOf(row.get("full_name"))), List.of("DNI", String.valueOf(row.get("dni"))), List.of("Capital", "S/ " + row.get("principal")), List.of("Total programado", "S/ " + row.get("total_due")), List.of("Saldo de capital", "S/ " + row.get("outstanding_principal")), List.of("Estado", String.valueOf(row.get("status"))))))); }

    private byte[] paymentPdf(Map<String,Object> row) { return reportPdf.render("Comprobante de pago", "Constancia de movimiento registrado", List.of(new ReportPdfRenderer.Section("Detalle", List.of("Concepto", "Valor"), List.of(List.of("Cliente", String.valueOf(row.get("full_name"))), List.of("DNI", String.valueOf(row.get("dni"))), List.of("Importe", "S/ " + row.get("amount")), List.of("Fecha efectiva", String.valueOf(row.get("paid_at"))), List.of("Registrado", String.valueOf(row.get("created_at"))), List.of("Método", String.valueOf(row.get("payment_method"))))))); }
    private byte[] loanReportBytes(Map<String,Object> loan, java.util.List<Map<String,Object>> installments, java.util.List<Map<String,Object>> payments) {
        var summary = List.of(List.of("Cliente", String.valueOf(loan.get("full_name"))), List.of("DNI", String.valueOf(loan.get("dni"))), List.of("Capital", "S/ " + loan.get("principal")), List.of("Total", "S/ " + loan.get("total_due")), List.of("Saldo", "S/ " + loan.get("outstanding_principal")), List.of("Estado", String.valueOf(loan.get("status"))));
        var installmentRows = installments.stream().map(i -> List.of(String.valueOf(i.get("installment_number")), String.valueOf(i.get("due_date")), "S/ " + i.get("amount_due"), "S/ " + i.get("amount_paid"), String.valueOf(i.get("status")))).toList();
        var paymentRows = payments.stream().map(p -> List.of(String.valueOf(p.get("paid_at")), "S/ " + p.get("amount"), String.valueOf(p.get("payment_method")), String.valueOf(p.get("notes")))).toList();
        return reportPdf.render("Reporte del préstamo", "Detalle operativo y trazabilidad de pagos", List.of(new ReportPdfRenderer.Section("Resumen", List.of("Concepto", "Valor"), summary), new ReportPdfRenderer.Section("Cuotas", List.of("N°", "Vencimiento", "Importe", "Pagado", "Estado"), installmentRows), new ReportPdfRenderer.Section("Pagos registrados", List.of("Fecha", "Importe", "Método", "Nota"), paymentRows)));
    }
    private String cleanPdf(String value) { return String.valueOf(value == null ? "" : value).replaceAll("[^\\x20-\\x7E]", " "); }

    @PostMapping("/loans/{id}/extension")
    public Mono<Map<String,Object>> extend(@PathVariable UUID id, @Valid @RequestBody ExtensionRequest r) { return db.sql("INSERT INTO loan_events(loan_id,event_type,previous_due_date,new_due_date,charge,notes) SELECT id,'EXTENSION',first_due_date,:newDate,:charge,:notes FROM loans WHERE id=:id RETURNING *").bind("id",id).bind("newDate",r.newDueDate()).bind("charge",r.charge()==null?BigDecimal.ZERO:r.charge()).bind("notes",r.notes()).fetch().one(); }

    @GetMapping("/cash/movements")
    public Flux<Map<String,Object>> cashMovements() { return db.sql("SELECT * FROM cash_movements ORDER BY created_at DESC").fetch().all(); }
    @PostMapping("/cash/movements")
    public Mono<Map<String,Object>> cashMovement(@Valid @RequestBody CashRequest r) { if(r.amount()==null||r.amount().signum()<=0)return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,"El importe debe ser positivo")); var query = db.sql("INSERT INTO cash_movements(movement_type,amount,source,reference_id,notes) VALUES(:type,:amount,:source,:reference,:notes) RETURNING *").bind("type",r.movementType()).bind("amount",r.amount()).bind("source",r.source()).bind("notes",r.notes()==null?"":r.notes()); query = r.referenceId()==null ? query.bindNull("reference", UUID.class) : query.bind("reference", r.referenceId()); return query.fetch().one(); }

    @GetMapping("/cash/closing")
    public Mono<Map<String, Object>> cashClosing(@RequestParam(required = false) LocalDate date) {
        return cashClosingSummary(date == null ? LocalDate.now() : date);
    }

    @PostMapping("/cash/closing")
    public Mono<Map<String, Object>> saveCashClosing(@Valid @RequestBody CashClosingRequest request) {
        LocalDate date = request.closingDate() == null ? LocalDate.now() : request.closingDate();
        if (request.actualBalance() == null || request.actualBalance().signum() < 0) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El saldo real no puede ser negativo"));
        }
        return tx.transactional(cashClosingSummary(date).flatMap(summary -> {
            BigDecimal expected = (BigDecimal) summary.get("expectedBalance");
            BigDecimal difference = request.actualBalance().subtract(expected);
            return db.sql("INSERT INTO cash_closings(closing_date,opening_balance,expected_balance,actual_balance,difference,notes) VALUES(:date,:opening,:expected,:actual,:difference,:notes) ON CONFLICT (closing_date) DO UPDATE SET opening_balance=EXCLUDED.opening_balance,expected_balance=EXCLUDED.expected_balance,actual_balance=EXCLUDED.actual_balance,difference=EXCLUDED.difference,notes=EXCLUDED.notes,created_at=now() RETURNING *")
                    .bind("date", date).bind("opening", summary.get("openingBalance")).bind("expected", expected)
                    .bind("actual", request.actualBalance()).bind("difference", difference)
                    .bind("notes", request.notes() == null ? "" : request.notes().trim()).fetch().one()
                    .flatMap(saved -> db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('CLOSE','CASH',NULL,:details)")
                            .bind("details", "Cierre de caja " + date + "; diferencia S/ " + difference).fetch().rowsUpdated().thenReturn(saved));
        }));
    }

    private Mono<Map<String, Object>> cashClosingSummary(LocalDate date) {
        String sql = """
                WITH movement_totals AS (
                    SELECT COALESCE(SUM(amount) FILTER (WHERE movement_type='INFLOW'),0) AS movement_inflows,
                           COALESCE(SUM(amount) FILTER (WHERE movement_type='OUTFLOW'),0) AS movement_outflows
                    FROM cash_movements WHERE created_at::date=:date
                ), totals AS (
                    SELECT
                      COALESCE((SELECT SUM(amount) FROM payments WHERE reversed_at IS NULL AND paid_at=:date),0)
                      + COALESCE((SELECT SUM(amount) FROM group_payments WHERE paid_at=:date),0)
                      + movement_inflows AS inflows,
                      COALESCE((SELECT SUM(principal) FROM loans WHERE disbursement_date=:date AND status<>'CANCELLED'),0)
                      + COALESCE((SELECT SUM(amount) FROM group_members WHERE disbursed_at::date=:date),0)
                      + COALESCE((SELECT SUM(amount_due) FROM bank_loan_installments WHERE paid_at=:date),0)
                      + COALESCE((SELECT SUM(amount) FROM business_expenses WHERE expense_date=:date),0)
                      + movement_outflows AS outflows
                    FROM movement_totals
                )
                SELECT :date AS closingDate,
                       COALESCE((SELECT actual_balance FROM cash_closings WHERE closing_date<:date ORDER BY closing_date DESC LIMIT 1),0) AS openingBalance,
                       inflows, outflows,
                       COALESCE((SELECT actual_balance FROM cash_closings WHERE closing_date=:date),NULL) AS actualBalance,
                       COALESCE((SELECT expected_balance FROM cash_closings WHERE closing_date=:date),NULL) AS savedExpectedBalance,
                       COALESCE((SELECT difference FROM cash_closings WHERE closing_date=:date),NULL) AS difference
                FROM totals
                """;
        return db.sql(sql).bind("date", date).fetch().one().map(row -> {
            BigDecimal opening = decimal(row.get("openingbalance"), row.get("openingBalance"));
            BigDecimal inflows = decimal(row.get("inflows"));
            BigDecimal outflows = decimal(row.get("outflows"));
            BigDecimal expected = opening.add(inflows).subtract(outflows);
            Map<String, Object> result = new HashMap<>();
            result.put("closingDate", date);
            result.put("openingBalance", opening);
            result.put("inflows", inflows);
            result.put("outflows", outflows);
            result.put("expectedBalance", expected);
            result.put("actualBalance", row.get("actualbalance"));
            result.put("difference", row.get("difference"));
            return result;
        });
    }

    private BigDecimal decimal(Object... values) {
        for (Object value : values) if (value instanceof BigDecimal amount) return amount;
        return BigDecimal.ZERO;
    }

    @GetMapping("/expenses")
    public Flux<Map<String,Object>> expenses() {
        return db.sql("SELECT id,title,description,amount,expense_date,created_at FROM business_expenses ORDER BY expense_date DESC,created_at DESC").fetch().all();
    }

    @PostMapping("/expenses")
    public Mono<Map<String,Object>> createExpense(@Valid @RequestBody ExpenseRequest r) {
        if (r.title() == null || r.title().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica el título del gasto"));
        }
        if (r.amount() == null || r.amount().signum() <= 0) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto del gasto debe ser positivo"));
        }
        return db.sql("INSERT INTO business_expenses(title,description,amount,expense_date) VALUES(:title,:description,:amount,:date) RETURNING id,title,description,amount,expense_date,created_at")
                .bind("title", r.title().trim())
                .bind("description", r.description() == null ? "" : r.description().trim())
                .bind("amount", r.amount())
            .bind("date", r.expenseDate() == null ? LocalDate.now() : r.expenseDate())
                .fetch().one();
    }

    @PostMapping("/loans/{id}/payments")
    public Mono<Map<String,Object>> registerPayment(@PathVariable UUID id, @Valid @RequestBody PaymentRequest r) {
        if (r.amount() == null || r.amount().signum() <= 0 || r.amount().scale() > 2)
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El pago debe ser positivo y tener como máximo 2 decimales"));
        String method = r.paymentMethod() == null || r.paymentMethod().isBlank() ? "CASH" : r.paymentMethod();
        String requestKey = r.requestId() == null || r.requestId().isBlank() ? UUID.randomUUID().toString() : r.requestId();
        Mono<Map<String,Object>> flow = db.sql("SELECT * FROM payments WHERE idempotency_key=:key").bind("key", requestKey).fetch().one()
                .switchIfEmpty(db.sql("SELECT id,outstanding_principal FROM loans WHERE id=:id AND status IN ('ACTIVE','OVERDUE') FOR UPDATE").bind("id", id).fetch().one()
                    .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "El préstamo no existe o ya está cerrado")))
                    .flatMap(loan -> db.sql("SELECT id,installment_number,amount_due,amount_paid,principal_due,interest_due,principal_paid,interest_paid,status FROM installments WHERE loan_id=:loan ORDER BY installment_number FOR UPDATE").bind("loan", id).fetch().all().collectList()
                        .flatMap(items -> allocatePayment(id, loan, items, r, method, requestKey))));
        return tx.transactional(flow);
    }

    private Mono<Map<String,Object>> allocatePayment(UUID loanId, Map<String,Object> loan, List<Map<String,Object>> items, PaymentRequest r, String method, String requestKey) {
        List<PaymentAllocationCalculator.InstallmentBalance> balances = items.stream()
                .map(item -> new PaymentAllocationCalculator.InstallmentBalance(
                        (UUID) item.get("id"), (BigDecimal) item.get("amount_due"), (BigDecimal) item.get("amount_paid"),
                        (BigDecimal) item.get("interest_due"), (BigDecimal) item.get("interest_paid"), (String) item.get("status")))
                .toList();
        PaymentAllocationCalculator.AllocationPlan plan;
        try {
            plan = paymentAllocation.calculate(balances, r.amount(), r.installmentId());
        } catch (IllegalArgumentException ex) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex));
        }
        var allocations = plan.allocations();
        BigDecimal principalPaid = plan.principalPaid();
        BigDecimal interestPaid = plan.interestPaid();
        BigDecimal oldPrincipal = (BigDecimal)loan.get("outstanding_principal");
        BigDecimal newPrincipal = oldPrincipal.subtract(principalPaid).max(BigDecimal.ZERO);
        UUID firstInstallment = allocations.get(0).installmentId();
        var insert = db.sql("INSERT INTO payments(loan_id,installment_id,idempotency_key,paid_at,amount,principal_paid,interest_paid,payment_method,notes) VALUES(:loan,:installment,:key,:paidAt,:amount,:principal,:interest,:method,:notes) RETURNING *")
                .bind("loan", loanId).bind("installment", firstInstallment).bind("key", requestKey).bind("paidAt", r.paidAt()==null?LocalDate.now():r.paidAt()).bind("amount", r.amount()).bind("principal", principalPaid).bind("interest", interestPaid).bind("method", method).bind("notes", r.notes()==null?"":r.notes());
        return insert.fetch().one().flatMap(payment -> {
            Mono<Void> updateAllocations = Flux.fromIterable(allocations).concatMap(a -> {
                Mono<Long> update = db.sql("UPDATE installments SET amount_paid=amount_paid+:amount,principal_paid=principal_paid+:principal,interest_paid=interest_paid+:interest,status=CASE WHEN amount_paid+:amount>=amount_due THEN 'PAID' ELSE 'PARTIAL' END WHERE id=:installment")
                        .bind("amount", a.amount()).bind("principal", a.principal()).bind("interest", a.interest()).bind("installment", a.installmentId()).fetch().rowsUpdated();
                return update.then(db.sql("INSERT INTO payment_allocations(payment_id,installment_id,amount,principal_paid,interest_paid) VALUES(:payment,:installment,:amount,:principal,:interest)").bind("payment", payment.get("id")).bind("installment", a.installmentId()).bind("amount", a.amount()).bind("principal", a.principal()).bind("interest", a.interest()).fetch().rowsUpdated());
            }).then();
            return updateAllocations
                .then(db.sql("UPDATE loans SET outstanding_principal=:principal,status=CASE WHEN NOT EXISTS(SELECT 1 FROM installments WHERE loan_id=:loan AND status<>'PAID') THEN 'PAID' ELSE 'ACTIVE' END,updated_at=now(),version=version+1 WHERE id=:loan").bind("principal", newPrincipal).bind("loan", loanId).fetch().rowsUpdated())
                .then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) VALUES('CREATE','PAYMENT',:id,:details)").bind("id", payment.get("id")).bind("details", "Pago registrado y distribuido entre " + allocations.size() + " cuota(s)").fetch().rowsUpdated()).thenReturn(payment);
        });
    }

    @GetMapping("/dashboard")
    public Mono<Map<String,Object>> dashboard() { return db.sql("""
            WITH capital AS (
                     SELECT COALESCE(MAX(total_capital),10000) AS total_capital
                     FROM capital_settings WHERE id=TRUE
                 ),
                 customers_total AS (
                     SELECT COUNT(*) FILTER (WHERE active) AS active_customers
                     FROM customers
                 ),
                 loan_totals AS (
                     SELECT
                         COALESCE(SUM(principal) FILTER (WHERE status IN ('ACTIVE','OVERDUE')),0) AS active_principal,
                         COALESCE(SUM(principal) FILTER (WHERE status <> 'CANCELLED'),0) AS all_principal,
                         COALESCE(SUM(total_due - principal) FILTER (WHERE status IN ('ACTIVE','OVERDUE')),0) AS projected_profit,
                         COALESCE(SUM(outstanding_principal) FILTER (WHERE status IN ('ACTIVE','OVERDUE')),0) AS outstanding,
                         COUNT(*) FILTER (WHERE status IN ('ACTIVE','OVERDUE')) AS active_loans,
                         COUNT(*) FILTER (WHERE status='OVERDUE') AS overdue_loans
                     FROM loans
                 ),
                 payment_totals AS (
                     SELECT
                         COALESCE(SUM(amount) FILTER (WHERE reversed_at IS NULL),0) AS collected,
                         COALESCE(SUM(principal_paid) FILTER (WHERE reversed_at IS NULL),0) AS principal_collected,
                         COALESCE(SUM(interest_paid) FILTER (WHERE reversed_at IS NULL),0) AS interest_collected,
                         COALESCE(SUM(amount) FILTER (WHERE reversed_at IS NULL AND paid_at >= date_trunc('month',CURRENT_DATE)::date),0) AS collected_this_month,
                         COUNT(*) FILTER (WHERE reversed_at IS NULL) AS payment_count
                     FROM payments
                 ),
                 group_member_totals AS (
                     SELECT gm.group_id, gm.id, gm.amount,
                            COALESCE(SUM(gi.amount_due),0) AS amount_due,
                            COALESCE(SUM(gi.amount_paid),0) AS amount_paid
                     FROM group_members gm
                     LEFT JOIN group_installments gi ON gi.group_member_id=gm.id
                     GROUP BY gm.group_id, gm.id, gm.amount
                 ),
                 group_totals AS (
                     SELECT
                         COALESCE(SUM(gmt.amount) FILTER (WHERE gl.status='DISBURSED'),0) AS active_principal,
                         COALESCE(SUM(gmt.amount) FILTER (WHERE gl.status IN ('DISBURSED','CLOSED')),0) AS all_principal,
                         COALESCE(SUM(LEAST(gmt.amount,gmt.amount_paid)) FILTER (WHERE gl.status IN ('DISBURSED','CLOSED')),0) AS principal_collected,
                         COALESCE(SUM(gmt.amount_due) FILTER (WHERE gl.status='DISBURSED'),0) AS amount_due,
                         COALESCE(SUM(GREATEST(gmt.amount-gmt.amount_paid,0)) FILTER (WHERE gl.status='DISBURSED'),0) AS outstanding
                     FROM group_member_totals gmt
                     JOIN group_loans gl ON gl.id=gmt.group_id
                 ),
                 group_payment_totals AS (
                     SELECT
                         COALESCE(SUM(gp.amount) FILTER (WHERE gl.status IN ('DISBURSED','CLOSED')),0) AS collected,
                         COALESCE(SUM(gp.amount) FILTER (WHERE gl.status IN ('DISBURSED','CLOSED') AND gp.paid_at >= date_trunc('month',CURRENT_DATE)::date),0) AS collected_this_month,
                         COUNT(*) FILTER (WHERE gl.status IN ('DISBURSED','CLOSED')) AS payment_count,
                         COALESCE(SUM(gp.amount),0) AS all_collected
                     FROM group_payments gp
                     JOIN group_installments gi ON gi.id=gp.group_installment_id
                     JOIN group_members gm ON gm.id=gi.group_member_id
                     JOIN group_loans gl ON gl.id=gm.group_id
                 ),
                 bank_totals AS (
                     SELECT
                         COALESCE(SUM(amount_due) FILTER (WHERE status='PAID'),0) AS paid,
                         COALESCE(SUM(amount_due) FILTER (WHERE status='PENDING'),0) AS pending
                     FROM bank_loan_installments
                 ),
                 cash_adjustments AS (
                     SELECT COALESCE(SUM(amount) FILTER (WHERE movement_type='OUTFLOW' AND source='LOAN_DELETION_PRESERVE_CASH'),0) AS phantom_outflow,
                            COALESCE((SELECT SUM(amount) FROM business_expenses),0) AS expenses
                     FROM cash_movements
                 ),
                 installment_totals AS (
                     SELECT
                         COALESCE(SUM(GREATEST(i.amount_due-i.amount_paid,0)) FILTER (WHERE i.status <> 'PAID' AND i.due_date < CURRENT_DATE),0) AS overdue_amount,
                         COALESCE(SUM(GREATEST(i.amount_due-i.amount_paid,0)) FILTER (WHERE i.status <> 'PAID' AND i.due_date = CURRENT_DATE),0) AS due_today,
                         COALESCE(SUM(GREATEST(i.amount_due-i.amount_paid,0)) FILTER (WHERE i.status <> 'PAID' AND i.due_date = CURRENT_DATE + 1),0) AS due_tomorrow
                     FROM installments i JOIN loans l ON l.id=i.loan_id
                     WHERE l.status IN ('ACTIVE','OVERDUE')
                 ),
                 group_installment_totals AS (
                     SELECT
                         COALESCE(SUM(GREATEST(gi.amount_due-gi.amount_paid,0)) FILTER (WHERE gi.status <> 'PAID' AND gi.due_date < CURRENT_DATE),0) AS overdue_amount,
                         COALESCE(SUM(GREATEST(gi.amount_due-gi.amount_paid,0)) FILTER (WHERE gi.status <> 'PAID' AND gi.due_date = CURRENT_DATE),0) AS due_today,
                         COALESCE(SUM(GREATEST(gi.amount_due-gi.amount_paid,0)) FILTER (WHERE gi.status <> 'PAID' AND gi.due_date = CURRENT_DATE + 1),0) AS due_tomorrow
                     FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id JOIN group_loans gl ON gl.id=gm.group_id
                     WHERE gl.status='DISBURSED'
                 )
            SELECT ct.active_customers,
                   c.total_capital,
                   lt.active_principal + gt.active_principal AS capital_placed,
                   pt.collected + gpt.collected AS collected,
                   pt.collected_this_month + gpt.collected_this_month AS collected_this_month,
                   pt.principal_collected + gt.principal_collected AS principal_collected,
                   pt.interest_collected + gpt.collected - gt.principal_collected AS interest_collected,
                   lt.projected_profit + gt.amount_due - gt.active_principal AS projected_profit,
                   pt.payment_count + gpt.payment_count AS payment_count,
                   lt.outstanding + gt.outstanding AS outstanding,
                   it.overdue_amount + git.overdue_amount AS overdue_amount,
                   it.due_today + git.due_today AS due_today,
                   it.due_tomorrow + git.due_tomorrow AS due_tomorrow,
                   lt.active_loans,
                   c.total_capital + pt.collected + gpt.all_collected - lt.all_principal - gt.all_principal - bt.paid - ca.phantom_outflow - ca.expenses AS available_capital,
                   c.total_capital + pt.collected + gpt.all_collected - lt.all_principal - gt.all_principal - bt.paid - ca.phantom_outflow - ca.expenses AS bank_balance,
                   ca.expenses AS total_expenses,
                   CASE WHEN lt.all_principal + gt.all_principal = 0 THEN 0
                        ELSE ROUND(((pt.principal_collected + gt.principal_collected) / (lt.all_principal + gt.all_principal)) * 100, 2)
                   END AS recovery_rate,
                   CURRENT_TIMESTAMP AS calculated_at,
                   bt.paid AS bank_loan_paid,
                   bt.pending AS bank_loan_pending,
                   lt.overdue_loans
            FROM capital c
            CROSS JOIN customers_total ct
            CROSS JOIN loan_totals lt
            CROSS JOIN payment_totals pt
            CROSS JOIN group_totals gt
            CROSS JOIN group_payment_totals gpt
            CROSS JOIN bank_totals bt
            CROSS JOIN cash_adjustments ca
            CROSS JOIN installment_totals it
            CROSS JOIN group_installment_totals git
            """).fetch().one(); }

    @GetMapping("/dashboard/cash-flow")
    public Flux<Map<String,Object>> dashboardCashFlow() { return db.sql("""
            WITH months AS (
                SELECT generate_series(
                    date_trunc('month', CURRENT_DATE) - INTERVAL '5 months',
                    date_trunc('month', CURRENT_DATE), INTERVAL '1 month'
                )::date AS month_start
            ), movements AS (
                SELECT date_trunc('month', paid_at)::date AS month_start, amount AS inflow, 0::numeric AS outflow
                FROM payments WHERE reversed_at IS NULL
                UNION ALL
                SELECT date_trunc('month', paid_at)::date, amount, 0::numeric
                FROM group_payments
                UNION ALL
                SELECT date_trunc('month', disbursement_date)::date, 0::numeric, principal
                FROM loans WHERE status <> 'CANCELLED'
                UNION ALL
                SELECT date_trunc('month', COALESCE(gm.disbursed_at::date, gl.start_date))::date, 0::numeric, gm.amount
                FROM group_members gm JOIN group_loans gl ON gl.id=gm.group_id
                WHERE gl.status IN ('DISBURSED','CLOSED')
                UNION ALL
                SELECT date_trunc('month', paid_at)::date, 0::numeric, amount_due
                FROM bank_loan_installments WHERE status='PAID' AND paid_at IS NOT NULL
                UNION ALL
                SELECT date_trunc('month', created_at)::date, 0::numeric, amount
                FROM cash_movements
                WHERE movement_type='OUTFLOW' AND source='LOAN_DELETION_PRESERVE_CASH'
                UNION ALL
                SELECT date_trunc('month', expense_date)::date, 0::numeric, amount
                FROM business_expenses
            )
            SELECT TO_CHAR(m.month_start,'Mon YYYY') AS period,
                   COALESCE(SUM(v.inflow),0) AS inflows,
                   COALESCE(SUM(v.outflow),0) AS outflows,
                   COALESCE(SUM(v.inflow),0)-COALESCE(SUM(v.outflow),0) AS net
            FROM months m LEFT JOIN movements v ON v.month_start=m.month_start
            GROUP BY m.month_start ORDER BY m.month_start
            """).fetch().all(); }

    public record LoanRequest(@NotNull UUID customerId, @NotNull @Positive BigDecimal principal, @NotNull BigDecimal interestRate, String ratePeriod, @NotNull Integer termCount, String paymentFrequency, LocalDate disbursementDate, @NotNull LocalDate firstDueDate, String notes, String requestId) {}
    public record LoanSimulationRequest(BigDecimal principal, BigDecimal interestRate, String ratePeriod, Integer termCount, String paymentFrequency, LocalDate firstDueDate) {}
    public record LoanEditRequest(@NotNull @Positive BigDecimal principal, @NotNull BigDecimal interestRate, String ratePeriod, @NotNull Integer termCount, String paymentFrequency, @NotNull LocalDate firstDueDate, String notes) {}
    public record IncreasePrincipalRequest(@NotNull @Positive BigDecimal amount) {}
    public record PaymentRequest(@NotNull @Positive BigDecimal amount, LocalDate paidAt, String paymentMethod, String notes, UUID installmentId, String requestId) {}
    public record PaymentDateRequest(@NotNull LocalDate paidAt) {}
    public record PaymentMethodRequest(@NotBlank String paymentMethod) {}
    public record ReversePaymentRequest(@NotBlank @Size(max=500) String reason) {}
    public record ExtensionRequest(@NotNull LocalDate newDueDate, @Positive BigDecimal charge, @Size(max=500) String notes) {}
    public record RenewalRequest(@NotNull LocalDate newDueDate, @Positive BigDecimal charge, @Size(max=500) String notes) {}
    public record CashRequest(@NotBlank String movementType, @NotNull @Positive BigDecimal amount, @NotBlank String source, UUID referenceId, String notes) {}
    public record CashClosingRequest(LocalDate closingDate, @NotNull BigDecimal actualBalance, String notes) {}
    public record ExpenseRequest(@NotBlank String title, String description, @NotNull @Positive BigDecimal amount, LocalDate expenseDate) {}
    public record NotificationRequest(@NotBlank String recipient, @NotBlank @Size(max=2000) String message, UUID referenceId) {}
    public record CapitalContributionRequest(@NotBlank String contributor, @NotNull @Positive BigDecimal amount, @NotNull LocalDate contributionDate, String notes) {}
    public record CapitalReturnRequest(@NotNull @Positive BigDecimal amount, String notes) {}
}

