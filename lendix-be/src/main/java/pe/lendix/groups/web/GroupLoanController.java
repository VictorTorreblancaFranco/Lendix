package pe.lendix.groups.web;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/group-loans")
public class GroupLoanController {
    private static final Set<String> METHODS = Set.of("CASH", "YAPE", "PLIN", "TRANSFER");
    private static final Set<String> DISBURSEMENT_METHODS = Set.of("CASH", "YAPE", "PLIN", "BIM", "INTERBANK", "BCP", "BBVA", "BANCO_FALABELLA", "SCOTIABANK", "BANBIF", "MIBANCO", "CAJA_HUANCAYO", "CAJA_ICA", "CAJA_AREQUIPA", "MIXED");
    private final DatabaseClient db;
    private final TransactionalOperator tx;

    public GroupLoanController(DatabaseClient db, TransactionalOperator tx) {
        this.db = db;
        this.tx = tx;
    }

    @GetMapping
    public Mono<ResponseEntity<List<Map<String, Object>>>> list() {
        return db.sql("SELECT g.*, "
                + "(SELECT COUNT(*) FROM group_members gm WHERE gm.group_id=g.id) AS member_count, "
                + "COALESCE((SELECT SUM(gm.amount) FROM group_members gm WHERE gm.group_id=g.id),0) AS total_disbursed, "
                + "COALESCE((SELECT SUM(gi.amount_paid) FROM group_installments gi JOIN group_members gmx ON gmx.id=gi.group_member_id WHERE gmx.group_id=g.id),0) AS total_collected "
                + "FROM group_loans g ORDER BY g.created_at DESC").fetch().all().collectList()
                .map(items -> ResponseEntity.ok()
                        .header(HttpHeaders.CACHE_CONTROL, "no-store, no-cache, must-revalidate")
                        .header("Pragma", "no-cache")
                        .body(items));
    }

    @PostMapping
    public Mono<Map<String, Object>> create(@RequestBody CreateGroupRequest request) {
        validateGroup(request);
        if (request.members() == null || request.members().size() < 2) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Un grupo necesita al menos 2 integrantes"));
        }
        String groupName = blank(request.name()) ? "Grupo sin nombre" : request.name().trim();
        Mono<Void> memberValidation = Flux.fromIterable(request.members()).concatMap(member -> db.sql("SELECT full_name,address,address_reference FROM customers WHERE id=:id AND active=true")
                        .bind("id", member.customerId()).fetch().one()
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uno de los clientes seleccionados no existe o está inactivo")))
                        .flatMap(customer -> {
                            List<String> missing = new ArrayList<>();
                            if (customer.get("address") == null || String.valueOf(customer.get("address")).isBlank()) missing.add("dirección");
                            if (customer.get("address_reference") == null || String.valueOf(customer.get("address_reference")).isBlank()) missing.add("referencia");
                            return Mono.just(missing.isEmpty() ? "" : String.valueOf(customer.get("full_name")) + ": falta " + String.join(" y ", missing));
                        })).collectList().flatMap(problems -> {
                            var missing = problems.stream().filter(problem -> !problem.isBlank()).toList();
                            if (missing.isEmpty()) return Mono.empty();
                            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                    "Completa estos clientes antes de crear el grupo: " + String.join("; ", missing) + "."));
                        });
        Mono<Map<String, Object>> flow = memberValidation.then(db.sql("INSERT INTO group_loans(code,name,promoter_name,promoter_phone,term_count,payment_frequency,start_date,late_fee_1_3,late_fee_4_5,late_fee_6_plus) "
                        + "VALUES('GRP-' || LPAD(nextval('group_loan_sequence')::text, 6, '0'),:name,:promoter,:phone,:terms,:frequency,:start,:fee13,:fee45,:fee6) RETURNING *")
                .bind("name", groupName).bind("promoter", request.promoterName().trim())
                .bind("terms", request.termCount()).bind("frequency", "WEEKLY").bind("start", request.startDate())
                .bind("fee13", fee(request.lateFee1To3(), 5)).bind("fee45", fee(request.lateFee4To5(), 10)).bind("fee6", fee(request.lateFee6Plus(), 15))
                .bind("phone", request.promoterPhone() == null ? "" : request.promoterPhone().trim()).fetch().one()
                .flatMap(group -> {
                    var groupId = group.get("id");
                    return Flux.fromIterable(request.members()).index().concatMap(index -> {
                        MemberRequest member = index.getT2();
                        return db.sql("SELECT id,address,address_reference FROM customers WHERE id=:id AND active=true").bind("id", member.customerId()).fetch().one()
                                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uno de los clientes no existe o está inactivo")))
                                .flatMap(customer -> {
                                    if (customer.get("address") == null || String.valueOf(customer.get("address")).isBlank() || customer.get("address_reference") == null || String.valueOf(customer.get("address_reference")).isBlank()) {
                                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Todos los integrantes deben tener dirección y referencia registradas"));
                                    }
                                    return db.sql("INSERT INTO group_members(group_id,customer_id,member_order,amount,weekly_due,promoter_commission) VALUES(:group,:customer,:order,:amount,:due,:commission) RETURNING id")
                                            .bind("group", groupId).bind("customer", member.customerId()).bind("order", index.getT1() + 1)
                                            .bind("amount", member.amount()).bind("due", member.weeklyDue()).bind("commission", money(member.promoterCommission()))
                                            .fetch().one().flatMapMany(saved -> Flux.range(0, request.termCount()).concatMap(n -> db.sql("INSERT INTO group_installments(group_member_id,installment_number,due_date,amount_due,promoter_commission) VALUES(:member,:number,:due,:amount,:commission)")
                                            .bind("member", saved.get("id")).bind("number", n + 1).bind("due", request.startDate().plusWeeks(n + 1))
                                                    .bind("amount", member.weeklyDue()).bind("commission", money(member.promoterCommission())).fetch().rowsUpdated())).then().thenReturn(group);
                                });
                    }).then(Mono.just(group));
                }));
        return tx.transactional(flow);
    }

    @GetMapping("/{id}")
    public Mono<Map<String, Object>> detail(@PathVariable UUID id) {
        return db.sql("SELECT * FROM group_loans WHERE id=:id").bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Grupo no encontrado")))
                .flatMap(group -> db.sql("SELECT gm.*, c.full_name,c.dni,c.phone,c.address,c.yape_phone,c.plin_phone,c.bank_name,c.account_type,c.account_number,c.cci, "
                        + "COALESCE(SUM(gi.amount_paid),0) AS collected, COUNT(gi.id) FILTER (WHERE gi.status='PENDING') AS pending_installments "
                        + "FROM group_members gm JOIN customers c ON c.id=gm.customer_id LEFT JOIN group_installments gi ON gi.group_member_id=gm.id WHERE gm.group_id=:id GROUP BY gm.id,c.id ORDER BY gm.member_order")
                        .bind("id", id).fetch().all().collectList().flatMap(members -> Flux.fromIterable(members).concatMap(member -> db.sql("SELECT gi.*, CASE WHEN gi.status='PENDING' AND gi.due_date < CURRENT_DATE THEN CASE WHEN CURRENT_DATE - gi.due_date <= 3 THEN g.late_fee_1_3 WHEN CURRENT_DATE - gi.due_date <= 5 THEN g.late_fee_4_5 ELSE g.late_fee_6_plus END ELSE gi.late_fee END AS late_fee FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id JOIN group_loans g ON g.id=gm.group_id WHERE gi.group_member_id=:member ORDER BY gi.installment_number")
                                .bind("member", member.get("id")).fetch().all().collectList().map(items -> Map.of("member", member, "installments", items))).collectList().map(items -> Map.of("group", group, "members", items))));
    }

    @PatchMapping("/{groupId}/members/{memberId}/documents")
    public Mono<Map<String, Object>> documents(@PathVariable UUID groupId, @PathVariable UUID memberId, @RequestBody DocumentRequest request) {
        return db.sql("UPDATE group_members SET dni_copy_received=:dni,utility_copy_received=:utility,contract_signed=:signed WHERE id=:member AND group_id=:group RETURNING *")
                .bind("group", groupId).bind("member", memberId).bind("dni", request.dni()).bind("utility", request.utility()).bind("signed", request.signed()).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Integrante no encontrado")));
    }

    @PatchMapping("/{groupId}/members/{memberId}/disbursement")
    public Mono<Map<String, Object>> memberDisbursement(@PathVariable UUID groupId, @PathVariable UUID memberId, @RequestBody DisbursementRequest request) {
        String method = request == null || blank(request.method()) ? "CASH" : request.method().trim().toUpperCase();
        if (!DISBURSEMENT_METHODS.contains(method)) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Destino de desembolso no válido"));
        var update = db.sql("UPDATE group_members SET disbursed=true,disbursement_method=:method,disbursement_reference=:reference,disbursed_at=now() WHERE id=:member AND group_id=:group RETURNING *")
                .bind("member", memberId).bind("group", groupId).bind("method", method);
        update = request == null || blank(request.reference()) ? update.bindNull("reference", String.class) : update.bind("reference", request.reference().trim());
        return update.fetch().one().switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Integrante no encontrado")));
    }

    @PostMapping("/{groupId}/members/{memberId}/installments/{installmentId}/reset")
    public Mono<Map<String, Object>> resetPayment(@PathVariable UUID groupId, @PathVariable UUID memberId, @PathVariable UUID installmentId) {
        Mono<Map<String, Object>> flow = db.sql("SELECT gi.id FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id WHERE gi.id=:installment AND gm.id=:member AND gm.group_id=:group FOR UPDATE")
                .bind("installment", installmentId).bind("member", memberId).bind("group", groupId).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Pago no encontrado en este grupo")))
                .flatMap(row -> db.sql("UPDATE group_installments SET amount_paid=0,late_fee=0,paid_at=NULL,payment_method=NULL,status='PENDING' WHERE id=:id RETURNING *")
                        .bind("id", installmentId).fetch().one()
                        .flatMap(updated -> db.sql("DELETE FROM group_payments WHERE group_installment_id=:id").bind("id", installmentId).fetch().rowsUpdated()
                                .then(db.sql("UPDATE group_loans SET status=CASE WHEN status='CLOSED' THEN 'DISBURSED' ELSE status END,updated_at=now() WHERE id=:group").bind("group", groupId).fetch().rowsUpdated())
                                .thenReturn(Map.of("reset", true, "installment", updated))));
        return tx.transactional(flow);
    }

    @PostMapping("/{groupId}/disburse")
    public Mono<Map<String, Object>> disburse(@PathVariable UUID groupId, @RequestBody(required = false) DisbursementRequest request) {
        String method = request == null || blank(request.method()) ? "CASH" : request.method().trim().toUpperCase();
        if (!DISBURSEMENT_METHODS.contains(method)) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Destino de desembolso no válido"));
        if (!"CASH".equals(method) && !"MIXED".equals(method) && (request == null || blank(request.reference()))) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica el número de celular, cuenta o CCI del destino"));
        return db.sql("SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE disbursed) AS marked, COALESCE(SUM(amount),0) AS requested, "
                + "COALESCE((SELECT total_capital FROM capital_settings WHERE id=TRUE),10000) "
                + "- COALESCE((SELECT SUM(outstanding_principal) FROM loans WHERE status IN ('ACTIVE','OVERDUE')),0) "
                + "- COALESCE((SELECT SUM(GREATEST(gm2.amount-COALESCE((SELECT SUM(gi2.amount_paid) FROM group_installments gi2 WHERE gi2.group_member_id=gm2.id),0),0)) FROM group_members gm2 JOIN group_loans gl2 ON gl2.id=gm2.group_id WHERE gl2.status='DISBURSED'),0) "
                + "+ COALESCE((SELECT SUM(interest_paid) FROM payments),0) AS available_capital "
                + "FROM group_members WHERE group_id=:group")
                .bind("group", groupId).fetch().one().flatMap(row -> {
                    long total = ((Number) row.get("total")).longValue();
                    long marked = ((Number) row.get("marked")).longValue();
                    BigDecimal requested = money(row.get("requested"));
                    BigDecimal available = money(row.get("available_capital"));
                    if (total == 0) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "El grupo no tiene integrantes"));
                    if (marked != total) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona el medio de desembolso de todas las personas"));
                    if (requested.compareTo(available) > 0) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Capital insuficiente para desembolsar este grupo. Disponible: S/ " + available));
                    var update = db.sql("UPDATE group_loans SET status='DISBURSED',disbursement_method=:method,disbursement_reference=:reference,updated_at=now() WHERE id=:group AND status='DRAFT' RETURNING id,status,disbursement_method,disbursement_reference")
                            .bind("group", groupId).bind("method", method);
                    update = request == null || blank(request.reference()) ? update.bindNull("reference", String.class) : update.bind("reference", request.reference().trim());
                    return update.fetch().one()
                            .flatMap(saved -> {
                                if ("MIXED".equals(method)) return Mono.just(saved);
                                var mark = db.sql("UPDATE group_members SET disbursed=true,disbursement_method=:method,disbursement_reference=:reference,disbursed_at=now() WHERE group_id=:group")
                                        .bind("group", groupId).bind("method", method);
                                mark = request == null || blank(request.reference()) ? mark.bindNull("reference", String.class) : mark.bind("reference", request.reference().trim());
                                return mark.fetch().rowsUpdated().thenReturn(saved);
                            })
                            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "El grupo ya fue desembolsado o no existe")));
                });
    }

    @PostMapping("/{groupId}/members/{memberId}/installments/{installmentId}/pay")
    public Mono<Map<String, Object>> pay(@PathVariable UUID groupId, @PathVariable UUID memberId, @PathVariable UUID installmentId, @RequestBody PayRequest request) {
        LocalDate paidAt = request.paidAt() == null ? LocalDate.now() : request.paidAt();
        String method = request.paymentMethod() == null ? "CASH" : request.paymentMethod().trim().toUpperCase();
        if (!METHODS.contains(method)) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medio de pago no válido"));
        Mono<Map<String, Object>> flow = db.sql("SELECT gi.*,g.status AS group_status,g.late_fee_1_3,g.late_fee_4_5,g.late_fee_6_plus,COALESCE((SELECT MIN(gi2.installment_number) FROM group_installments gi2 JOIN group_members gm2 ON gm2.id=gi2.group_member_id WHERE gm2.group_id=g.id AND gi2.status='PENDING'),g.term_count + 1) AS current_round FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id JOIN group_loans g ON g.id=gm.group_id WHERE g.id=:group AND gm.id=:member AND gi.id=:installment FOR UPDATE")
                .bind("group", groupId).bind("member", memberId).bind("installment", installmentId).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuota no encontrada")))
                .flatMap(row -> {
                    if ("PAID".equals(String.valueOf(row.get("status")))) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "La cuota ya está pagada"));
                    if ("DRAFT".equals(String.valueOf(row.get("group_status")))) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Primero debes desembolsar el grupo para activar sus cuotas"));
                    int currentRound = ((Number) row.get("current_round")).intValue();
                    int requestedRound = ((Number) row.get("installment_number")).intValue();
                    if (requestedRound != currentRound) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "La cuota grupal activa es la #" + currentRound + ". Primero deben cerrar esa cuota todos los integrantes."));
                    LocalDate due = (LocalDate) row.get("due_date");
                    long days = Math.max(0, ChronoUnit.DAYS.between(due, paidAt));
                    BigDecimal late = days <= 0 ? BigDecimal.ZERO : days <= 3 ? money(row.get("late_fee_1_3")) : days <= 5 ? money(row.get("late_fee_4_5")) : money(row.get("late_fee_6_plus"));
                    BigDecimal amount = money(row.get("amount_due")).add(late);
                    return db.sql("UPDATE group_installments SET amount_paid=:amount,late_fee=:fee,paid_at=:paidAt,payment_method=:method,status='PAID' WHERE id=:id RETURNING *")
                            .bind("amount", amount).bind("fee", late).bind("paidAt", paidAt).bind("method", method).bind("id", installmentId).fetch().one()
                            .flatMap(updated -> db.sql("INSERT INTO group_payments(group_installment_id,amount,late_fee,promoter_commission,paid_at,payment_method,notes) VALUES(:installment,:amount,:fee,:commission,:paidAt,:method,:notes)")
                                    .bind("installment", installmentId).bind("amount", amount).bind("fee", late).bind("commission", row.get("promoter_commission")).bind("paidAt", paidAt).bind("method", method).bind("notes", request.notes() == null ? "" : request.notes()).fetch().rowsUpdated().thenReturn(Map.of("installment", updated, "lateFee", late, "total", amount)))
                                    .flatMap(result -> db.sql("SELECT COUNT(*) AS pending FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id WHERE gm.group_id=:group AND gi.status='PENDING'").bind("group", groupId).fetch().one().flatMap(count -> ((Number) count.get("pending")).longValue() == 0
                                            ? db.sql("UPDATE group_loans SET status='CLOSED',updated_at=now() WHERE id=:group").bind("group", groupId).fetch().rowsUpdated().thenReturn(result)
                                            : Mono.just(result)));
                });
        return tx.transactional(flow);
    }

    @PostMapping("/{groupId}/pay-all")
    public Mono<Map<String, Object>> payAll(@PathVariable UUID groupId, @RequestBody PayAllRequest request) {
        LocalDate paidAt = request == null || request.paidAt() == null ? LocalDate.now() : request.paidAt();
        String method = request == null || blank(request.paymentMethod()) ? "CASH" : request.paymentMethod().trim().toUpperCase();
        if (!METHODS.contains(method)) return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medio de pago no válido"));
        Mono<Map<String, Object>> flow = db.sql("SELECT gi.*,g.status AS group_status,g.late_fee_1_3,g.late_fee_4_5,g.late_fee_6_plus FROM group_installments gi JOIN group_members gm ON gm.id=gi.group_member_id JOIN group_loans g ON g.id=gm.group_id WHERE g.id=:group AND gi.status='PENDING' AND gi.installment_number=COALESCE((SELECT MIN(gi2.installment_number) FROM group_installments gi2 JOIN group_members gm2 ON gm2.id=gi2.group_member_id WHERE gm2.group_id=g.id AND gi2.status='PENDING'),g.term_count + 1) ORDER BY gi.due_date,gi.installment_number FOR UPDATE")
                .bind("group", groupId).fetch().all().collectList().flatMap(items -> {
                    if (items.isEmpty()) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "No hay cuotas pendientes en este grupo"));
                    if ("DRAFT".equals(String.valueOf(items.get(0).get("group_status")))) return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Primero debes desembolsar el grupo para activar sus cuotas"));
                    return Flux.fromIterable(items).concatMap(row -> {
                        LocalDate due = (LocalDate) row.get("due_date");
                        long days = Math.max(0, ChronoUnit.DAYS.between(due, paidAt));
                        BigDecimal late = days <= 0 ? BigDecimal.ZERO : days <= 3 ? money(row.get("late_fee_1_3")) : days <= 5 ? money(row.get("late_fee_4_5")) : money(row.get("late_fee_6_plus"));
                        BigDecimal amount = money(row.get("amount_due")).add(late);
                        return db.sql("UPDATE group_installments SET amount_paid=:amount,late_fee=:fee,paid_at=:paidAt,payment_method=:method,status='PAID' WHERE id=:id")
                                .bind("amount", amount).bind("fee", late).bind("paidAt", paidAt).bind("method", method).bind("id", row.get("id")).fetch().rowsUpdated()
                                .then(db.sql("INSERT INTO group_payments(group_installment_id,amount,late_fee,promoter_commission,paid_at,payment_method,notes) VALUES(:installment,:amount,:fee,:commission,:paidAt,:method,:notes)")
                                        .bind("installment", row.get("id")).bind("amount", amount).bind("fee", late).bind("commission", row.get("promoter_commission")).bind("paidAt", paidAt).bind("method", method).bind("notes", "Pago general del grupo").fetch().rowsUpdated());
                    }).then(db.sql("UPDATE group_loans SET status=CASE WHEN NOT EXISTS (SELECT 1 FROM group_installments gi2 JOIN group_members gm2 ON gm2.id=gi2.group_member_id WHERE gm2.group_id=:group AND gi2.status='PENDING') THEN 'CLOSED' ELSE status END,updated_at=now() WHERE id=:group").bind("group", groupId).fetch().rowsUpdated()).thenReturn(Map.of("paidInstallments", items.size(), "paymentMethod", method));
                });
        return tx.transactional(flow);
    }

    @GetMapping(value = "/{id}/contracts", produces = MediaType.APPLICATION_PDF_VALUE)
    public Mono<ResponseEntity<ByteArrayResource>> contracts(@PathVariable UUID id) {
        return detail(id).flatMap(data -> Mono.fromCallable(() -> buildPdf(data)).map(bytes -> ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=lendix-grupo-" + id + ".pdf").contentType(MediaType.APPLICATION_PDF).body(new ByteArrayResource(bytes))));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteGroup(@PathVariable UUID id) {
        return db.sql("DELETE FROM group_loans WHERE id=:id").bind("id", id).fetch().rowsUpdated().flatMap(count -> count == 0 ? Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Grupo no encontrado")) : Mono.empty());
    }

    private void validateGroup(CreateGroupRequest r) {
        if (r == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa los datos del grupo");
        if (blank(r.name())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escribe el nombre del grupo");
        if (blank(r.promoterName())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona la promotora");
        if (r.promoterPhone() == null || !r.promoterPhone().matches("9\\d{8}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El celular de la promotora debe tener 9 dígitos y comenzar con 9");
        if (r.termCount() == null || r.termCount() < 1 || r.termCount() > 365) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El número de cuotas debe estar entre 1 y 365");
        if (r.startDate() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona la fecha de creación o desembolso");
        if (r.lateFee1To3() != null && r.lateFee1To3().signum() < 0 || r.lateFee4To5() != null && r.lateFee4To5().signum() < 0 || r.lateFee6Plus() != null && r.lateFee6Plus().signum() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Las moras no pueden ser negativas");
        if (r.members() == null || r.members().size() < 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agrega al menos 2 integrantes");
        Set<UUID> customers = new HashSet<>();
        for (MemberRequest member : r.members()) {
            if (member == null || member.customerId() == null || !customers.add(member.customerId())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hay integrantes repetidos o inválidos");
            if (member.amount() == null || member.amount().signum() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada monto debe ser mayor que cero");
            if (member.weeklyDue() == null || member.weeklyDue().signum() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada cuota semanal debe ser mayor que cero");
            if (member.promoterCommission() != null && member.promoterCommission().signum() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La comisión no puede ser negativa");
        }
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static BigDecimal fee(BigDecimal value, int fallback) { return value == null ? BigDecimal.valueOf(fallback) : money(value); }
    private static BigDecimal money(Object value) { return new BigDecimal(String.valueOf(value == null ? "0" : value)).setScale(2, java.math.RoundingMode.HALF_UP); }

    private byte[] buildPdf(Map<String, Object> data) throws Exception {
        Map<String, Object> group = (Map<String, Object>) data.get("group");
        List<Map<String, Object>> members = (List<Map<String, Object>>) data.get("members");
        try (PDDocument document = new PDDocument()) {
            for (Map<String, Object> item : members) {
                Map<String, Object> member = (Map<String, Object>) item.get("member");
                PDPage page = new PDPage(PDRectangle.A4); document.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(document, page)) {
                    drawIndividualContract(document, out, group, member);
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); document.save(bytes); return bytes.toByteArray();
        }
    }
    private static void drawIndividualContract(PDDocument document, PDPageContentStream out, Map<String, Object> group, Map<String, Object> member) throws Exception {
        final float left = 42, width = 511;
        out.setStrokingColor(new Color(38, 91, 103));
        out.setLineWidth(1.2f);
        out.moveTo(left, 800); out.lineTo(left + width, 800); out.stroke();
        text(out, "LENDIX", left, 775, 22, true);
        text(out, "DOCUMENTO PRIVADO", left + 390, 778, 9, true);
        text(out, "CONTRATO INDIVIDUAL DE PRESTAMO", left, 744, 16, true);
        text(out, "Y GARANTIA SOLIDARIA", left, 724, 12, true);
        text(out, "Contrato individual. Solo firma la persona prestataria identificada en este documento.", left, 704, 9, false);
        out.setStrokingColor(new Color(190, 210, 210)); out.setLineWidth(.7f); out.moveTo(left, 690); out.lineTo(left + width, 690); out.stroke();

        float y = 670;
        y = section(out, "1. IDENTIFICACION DEL PRESTATARIO", y, left, width);
        text(out, "Nombre completo: " + clean(member.get("full_name")), left + 12, y, 9, false);
        text(out, "DNI: " + clean(member.get("dni")), left + 330, y, 9, false); y -= 16;
        text(out, "Domicilio declarado: " + clean(member.get("address")), left + 12, y, 9, false); y -= 16;
        text(out, "Telefono: " + clean(member.get("phone")), left + 12, y, 9, false);
        text(out, "Grupo: " + clean(group.get("name")) + "  ·  Codigo: " + clean(group.get("code")), left + 190, y, 9, false); y -= 22;

        y = section(out, "2. CONDICIONES DEL PRESTAMO", y, left, width);
        text(out, "Monto recibido: S/ " + clean(member.get("amount")), left + 12, y, 9, false);
        text(out, "Cuota semanal: S/ " + clean(member.get("weekly_due")), left + 190, y, 9, false);
        text(out, "Plazo: " + clean(group.get("term_count")) + " cuotas", left + 370, y, 9, false); y -= 16;
        text(out, "Frecuencia: semanal, cada 7 dias", left + 12, y, 9, false);
        text(out, "Primer vencimiento: " + datePlusWeek(group.get("start_date")), left + 190, y, 9, false); y -= 16;
        text(out, "Mora por dias: 1-3 dias S/ " + clean(group.get("late_fee_1_3")) + " · 4-5 dias S/ " + clean(group.get("late_fee_4_5")) + " · 6+ dias S/ " + clean(group.get("late_fee_6_plus")), left + 12, y, 8, false); y -= 22;

        y = section(out, "3. DECLARACION Y DESTINO", y, left, width);
        y = paragraph(out, "Yo, " + clean(member.get("full_name")) + ", DNI " + clean(member.get("dni")) + ", declaro recibir de Lendix S/ " + clean(member.get("amount")) + " para una necesidad personal y me obligo a devolverlo en " + clean(group.get("term_count")) + " cuotas semanales de S/ " + clean(member.get("weekly_due")) + ". Declaro que la informacion y condiciones fueron explicadas y son correctas.", left + 12, y, width - 24, 8, 10); y -= 5;

        y = section(out, "4. OBLIGACIONES DEL PRESTATARIO", y, left, width);
        y = paragraph(out, "a) Pagar cada cuota en la fecha indicada.  b) Informar cualquier dificultad de pago.  c) Mantener actualizado mi domicilio y telefono.  d) Cumplir el cronograma hasta cancelar la deuda y los cargos aplicables.", left + 12, y, width - 24, 8, 10); y -= 5;

        y = section(out, "5. GARANTIA SOLIDARIA DEL GRUPO", y, left, width);
        y = paragraph(out, "Acepto la garantia solidaria: si una persona no paga, contribuire con el grupo a completar la cuota correspondiente. Si se ausenta o deja de pagar, mantendre este apoyo hasta cancelar la obligacion grupal, sin eliminar la responsabilidad individual del incumplido.", left + 12, y, width - 24, 8, 10); y -= 5;

        y = section(out, "6. INCUMPLIMIENTO Y MORA", y, left, width);
        y = paragraph(out, "El pago posterior al vencimiento puede generar la mora indicada. El incumplimiento se registrara y podra requerir la regularizacion del grupo mediante los mecanismos acordados y la normativa aplicable.", left + 12, y, width - 24, 8, 10); y -= 5;

        y = section(out, "7. ACEPTACION", y, left, width);
        y = paragraph(out, "Declaro comprender las fechas, importes, mora y garantia solidaria. Firmo voluntariamente. Este contrato corresponde solo a la persona prestataria identificada arriba y no requiere la firma de otros integrantes.", left + 12, y, width - 24, 8, 10);

        // Reserve a fixed, clean signature area at the bottom of every page.
        float signY = 105;
        out.setStrokingColor(new Color(120, 140, 145)); out.setLineWidth(.6f);
        out.moveTo(left + 18, signY); out.lineTo(left + 230, signY); out.stroke();
        out.moveTo(left + 285, signY); out.lineTo(left + width - 18, signY); out.stroke();
        text(out, "Firma del prestatario", left + 55, signY - 17, 9, true);
        PDImageXObject adminSignature = PDImageXObject.createFromByteArray(document, cleanSignaturePng(), "admin-signature");
        out.drawImage(adminSignature, left + 310, signY + 2, 160, 95);
        text(out, "Firma del administrador", left + 330, signY - 17, 9, true);
        text(out, "Nombre: " + clean(member.get("full_name")), left + 18, signY - 34, 8, false);
        text(out, "Lendix · Administracion", left + 285, signY - 34, 8, false);
        text(out, "DNI: " + clean(member.get("dni")), left + 18, signY - 49, 8, false);
        text(out, "Fecha de firma: ____________________", left + 285, signY - 49, 8, false);
        text(out, "Modelo individual de prestamo grupal · Conservar una copia firmada", left, 42, 8, false);
    }
    private static byte[] cleanSignaturePng() throws Exception {
        BufferedImage source = ImageIO.read(GroupLoanController.class.getResourceAsStream("/admin-signature.png"));
        BufferedImage clean = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int rgb = source.getRGB(x, y);
                int red = (rgb >> 16) & 0xff, green = (rgb >> 8) & 0xff, blue = rgb & 0xff;
                int luminance = (red * 299 + green * 587 + blue * 114) / 1000;
                int alpha = luminance >= 235 ? 0 : Math.min(255, Math.max(0, (235 - luminance) * 4));
                clean.setRGB(x, y, (alpha << 24));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(clean, "png", bytes);
        return bytes.toByteArray();
    }
    private static float section(PDPageContentStream out, String title, float y, float x, float width) throws Exception {
        out.setNonStrokingColor(new Color(235, 245, 244)); out.addRect(x, y - 3, width, 16); out.fill();
        out.setNonStrokingColor(new Color(18, 52, 66)); text(out, title, x + 10, y + 1, 8, true); return y - 23;
    }
    private static float paragraph(PDPageContentStream out, String value, float x, float y, float width, int size, float leading) throws Exception {
        for (String line : wrap(clean(value), Math.max(45, (int) (width / (size * .52f))))) { text(out, line, x, y, size, false); y -= leading; }
        return y;
    }
    private static List<String> wrap(String value, int maxChars) {
        List<String> lines = new ArrayList<>(); StringBuilder line = new StringBuilder();
        for (String word : value.split("\\s+")) { if (line.length() + word.length() + 1 > maxChars && line.length() > 0) { lines.add(line.toString()); line.setLength(0); } if (line.length() > 0) line.append(' '); line.append(word); }
        if (line.length() > 0) lines.add(line.toString()); return lines;
    }
    private static String datePlusWeek(Object value) { try { return String.valueOf(LocalDate.parse(String.valueOf(value)).plusWeeks(1)); } catch (Exception ignored) { return String.valueOf(value == null ? "" : value); } }
    private static void text(PDPageContentStream out, String value, float x, float y, int size, boolean bold) throws Exception { out.beginText(); out.setFont(new PDType1Font(bold ? Standard14Fonts.FontName.HELVETICA_BOLD : Standard14Fonts.FontName.HELVETICA), size); out.newLineAtOffset(x, y); out.showText(clean(value)); out.endText(); }
    private static String clean(Object value) { return String.valueOf(value == null ? "" : value).replaceAll("[^\\x20-\\x7E]", " "); }

    public record CreateGroupRequest(String name, String promoterName, String promoterPhone, Integer termCount, LocalDate startDate, BigDecimal lateFee1To3, BigDecimal lateFee4To5, BigDecimal lateFee6Plus, List<MemberRequest> members) {}
    public record MemberRequest(UUID customerId, BigDecimal amount, BigDecimal weeklyDue, BigDecimal promoterCommission) {}
    public record DocumentRequest(Boolean dniCopyReceived, Boolean utilityCopyReceived, Boolean contractSigned) {
        public boolean dni() { return Boolean.TRUE.equals(dniCopyReceived); }
        public boolean utility() { return Boolean.TRUE.equals(utilityCopyReceived); }
        public boolean signed() { return Boolean.TRUE.equals(contractSigned); }
    }
    public record PayRequest(BigDecimal amount, LocalDate paidAt, String paymentMethod, String notes) {}
    public record PayAllRequest(LocalDate paidAt, String paymentMethod) {}
    public record DisbursementRequest(String method, String reference) {}
}
