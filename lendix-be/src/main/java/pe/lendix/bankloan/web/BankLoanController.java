package pe.lendix.bankloan.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Manages the application's external bank-loan obligation and its cash impact. */
@RestController
@RequestMapping("/api/v1/bank-loans")
public class BankLoanController {
    private final DatabaseClient db;
    private final TransactionalOperator tx;

    public BankLoanController(DatabaseClient db, TransactionalOperator tx) {
        this.db = db;
        this.tx = tx;
    }

    @GetMapping
    public Flux<Map<String, Object>> findAll() {
        return db.sql("SELECT l.id,l.lender_name,l.principal,l.installment_count,l.status,l.start_date,l.created_at,l.updated_at, "
                + "COALESCE((SELECT i.amount_due FROM bank_loan_installments i WHERE i.bank_loan_id=l.id ORDER BY i.installment_number LIMIT 1),0) AS installment_amount, "
                + "(SELECT COUNT(*) FROM bank_loan_installments i WHERE i.bank_loan_id=l.id AND i.status='PAID') AS paid_count "
                + "FROM bank_loans l ORDER BY l.created_at DESC").fetch().all();
    }

    @GetMapping("/summary")
    public Mono<Map<String, Object>> summary() {
        return db.sql("SELECT COUNT(l.id) AS active_loans, COALESCE(SUM(l.principal),0) AS total_borrowed, "
                        + "COALESCE(SUM(s.total_scheduled),0) AS total_to_repay, "
                        + "COALESCE(SUM(s.total_paid),0) AS total_paid, COALESCE(SUM(s.total_pending),0) AS total_pending, "
                        + "COALESCE(SUM(s.total_scheduled),0)-COALESCE(SUM(l.principal),0) AS estimated_interest "
                        + "FROM bank_loans l LEFT JOIN (SELECT bank_loan_id, SUM(amount_due) AS total_scheduled, "
                        + "SUM(CASE WHEN status='PAID' THEN amount_due ELSE 0 END) AS total_paid, "
                        + "SUM(CASE WHEN status<>'PAID' THEN amount_due ELSE 0 END) AS total_pending "
                        + "FROM bank_loan_installments GROUP BY bank_loan_id) s ON s.bank_loan_id=l.id")
                .fetch().one();
    }

    @GetMapping("/{id}/installments")
    public Flux<Map<String, Object>> installments(@PathVariable UUID id) {
        return db.sql("SELECT id,bank_loan_id,installment_number,due_date,amount_due,status,paid_at "
                + "FROM bank_loan_installments WHERE bank_loan_id=:id ORDER BY installment_number")
                .bind("id", id).fetch().all();
    }

    @PutMapping("/{loanId}/installments/{installmentId}")
    public Mono<Map<String, Object>> updateInstallmentDueDate(@PathVariable UUID loanId,
                                                               @PathVariable UUID installmentId,
                                                               @Valid @RequestBody UpdateInstallmentRequest request) {
        return db.sql("UPDATE bank_loan_installments SET due_date=:due_date "
                        + "WHERE id=:installment AND bank_loan_id=:loan "
                        + "RETURNING id,bank_loan_id,installment_number,due_date,amount_due,status,paid_at")
                .bind("due_date", request.dueDate()).bind("installment", installmentId).bind("loan", loanId)
                .fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuota no encontrada")))
                .flatMap(updated -> db.sql("UPDATE bank_loans SET updated_at=now() WHERE id=:loan")
                        .bind("loan", loanId).fetch().rowsUpdated().thenReturn(updated));
    }

    @PutMapping("/{loanId}/schedule")
    public Mono<Map<String, Object>> updateSchedule(@PathVariable UUID loanId,
                                                     @Valid @RequestBody UpdateScheduleRequest request) {
        return db.sql("SELECT id FROM bank_loans WHERE id=:loan")
                .bind("loan", loanId).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Préstamo bancario no encontrado")))
                .flatMap(ignored -> db.sql("UPDATE bank_loan_installments SET due_date=:first_due + ((installment_number - 1) * interval '1 month') WHERE bank_loan_id=:loan")
                        .bind("first_due", request.firstDueDate()).bind("loan", loanId).fetch().rowsUpdated())
                .flatMap(updated -> db.sql("UPDATE bank_loans SET updated_at=now() WHERE id=:loan")
                        .bind("loan", loanId).fetch().rowsUpdated().thenReturn(Map.of("updated_installments", updated)));
    }

    @PostMapping
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@Valid @RequestBody CreateBankLoanRequest request) {
        if (request.installmentCount() > 360) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El préstamo no puede superar 360 cuotas"));
        }
        int paidInstallments = request.paidInstallments() == null ? 0 : request.paidInstallments();
        if (paidInstallments < 0 || paidInstallments > request.installmentCount()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El avance debe estar entre 0 y el total de cuotas"));
        }
        LocalDate start = request.startDate() == null ? LocalDate.now() : request.startDate();
        LocalDate firstDue = request.firstDueDate() == null ? start.plusMonths(1) : request.firstDueDate();
        BigDecimal base = request.installmentAmount() == null
                ? request.principal().divide(BigDecimal.valueOf(request.installmentCount()), 2, java.math.RoundingMode.DOWN)
                : request.installmentAmount();
        BigDecimal remainder = request.installmentAmount() == null
                ? request.principal().subtract(base.multiply(BigDecimal.valueOf(request.installmentCount())))
                : BigDecimal.ZERO;
        return tx.transactional(db.sql("INSERT INTO bank_loans(lender_name,principal,installment_count,start_date) "
                + "VALUES(:name,:principal,:count,:start) RETURNING *")
                .bind("name", request.lenderName().trim())
                .bind("principal", request.principal())
                .bind("count", request.installmentCount())
                .bind("start", start).fetch().one()
                .flatMap(loan -> Flux.range(1, request.installmentCount())
                        .concatMap(number -> db.sql("INSERT INTO bank_loan_installments(bank_loan_id,installment_number,due_date,amount_due) "
                                + "VALUES(:loan,:number,:due,:amount)")
                                .bind("loan", loan.get("id"))
                                .bind("number", number)
                                .bind("due", firstDue.plusMonths(number - 1))
                                .bind("amount", number == request.installmentCount() ? base.add(remainder) : base)
                                .fetch().rowsUpdated())
                        .then(paidInstallments == 0 ? Mono.just(loan) :
                                db.sql("UPDATE bank_loan_installments SET status='PAID',paid_at=:paidAt WHERE bank_loan_id=:loan AND installment_number<=:paid")
                                        .bind("paidAt", LocalDate.now()).bind("loan", loan.get("id")).bind("paid", paidInstallments)
                                        .fetch().rowsUpdated()
                                        .then(db.sql("INSERT INTO cash_movements(movement_type,amount,source,reference_id,notes) SELECT 'OUTFLOW',COALESCE(SUM(amount_due),0),'BANK_LOAN_INITIAL_PROGRESS',:reference,:notes FROM bank_loan_installments WHERE bank_loan_id=:loan AND status='PAID'")
                                                .bind("reference", loan.get("id")).bind("loan", loan.get("id"))
                                                .bind("notes", "Avance inicial registrado al crear la obligación")
                                                .fetch().rowsUpdated())
                                        .thenReturn(loan))));
    }

    @PutMapping("/{id}")
    public Mono<Map<String, Object>> update(@PathVariable UUID id, @Valid @RequestBody UpdateBankLoanRequest request) {
        return tx.transactional(db.sql("SELECT l.*, (SELECT COUNT(*) FROM bank_loan_installments i WHERE i.bank_loan_id=l.id AND i.status='PAID') AS paid_count "
                        + "FROM bank_loans l WHERE l.id=:id FOR UPDATE")
                .bind("id", id).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Préstamo bancario no encontrado")))
                .flatMap(current -> {
                    int paid = ((Number) current.get("paid_count")).intValue();
                    int currentCount = ((Number) current.get("installment_count")).intValue();
                    if (paid > 0 && request.installmentCount() != currentCount) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,
                                "No puedes cambiar el número de cuotas después de registrar pagos"));
                    }
                    LocalDate start = request.startDate() == null ? (LocalDate) current.get("start_date") : request.startDate();
                    LocalDate firstDue = request.firstDueDate() == null ? start.plusMonths(1) : request.firstDueDate();
                    return db.sql("UPDATE bank_loans SET lender_name=:name,principal=:principal,installment_count=:count,start_date=:start,updated_at=now() WHERE id=:id RETURNING *")
                            .bind("name", request.lenderName().trim()).bind("principal", request.principal())
                            .bind("count", request.installmentCount()).bind("start", start).bind("id", id).fetch().one()
                            .flatMap(updated -> {
                                if (request.installmentCount() != currentCount) {
                                    return db.sql("DELETE FROM bank_loan_installments WHERE bank_loan_id=:id").bind("id", id).fetch().rowsUpdated()
                                            .thenMany(Flux.range(1, request.installmentCount()).concatMap(number -> db.sql("INSERT INTO bank_loan_installments(bank_loan_id,installment_number,due_date,amount_due) VALUES(:loan,:number,:due,:amount)")
                                                    .bind("loan", id).bind("number", number).bind("due", firstDue.plusMonths(number - 1)).bind("amount", request.installmentAmount()).fetch().rowsUpdated()))
                                            .then(Mono.just(updated));
                                }
                                return db.sql("UPDATE bank_loan_installments SET due_date=:due_base + ((installment_number - 1) * interval '1 month'),amount_due=:amount WHERE bank_loan_id=:loan AND status<>'PAID'")
                                        .bind("due_base", firstDue).bind("amount", request.installmentAmount()).bind("loan", id).fetch().rowsUpdated()
                                        .thenReturn(updated);
                            });
                }));
    }

    @PostMapping("/{loanId}/installments/{installmentId}/pay")
    public Mono<Map<String, Object>> pay(@PathVariable UUID loanId, @PathVariable UUID installmentId,
                                         @Valid @RequestBody PayInstallmentRequest request) {
        LocalDate paidAt = request.paidAt() == null ? LocalDate.now() : request.paidAt();
        return tx.transactional(db.sql("SELECT i.id,i.amount_due,i.status,l.status AS loan_status "
                + "FROM bank_loan_installments i JOIN bank_loans l ON l.id=i.bank_loan_id "
                + "WHERE i.id=:installment AND i.bank_loan_id=:loan FOR UPDATE")
                .bind("installment", installmentId).bind("loan", loanId).fetch().one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cuota no encontrada")))
                .flatMap(row -> {
                    if ("PAID".equals(row.get("status"))) {
                        return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "La cuota ya fue pagada"));
                    }
                    BigDecimal amount = (BigDecimal) row.get("amount_due");
                    return db.sql("UPDATE bank_loan_installments SET status='PAID',paid_at=:paidAt WHERE id=:id")
                            .bind("paidAt", paidAt).bind("id", installmentId).fetch().rowsUpdated()
                            .then(db.sql("INSERT INTO cash_movements(movement_type,amount,source,reference_id,notes) "
                                    + "VALUES('OUTFLOW',:amount,'BANK_LOAN_INSTALLMENT',:reference,:notes) RETURNING id")
                                    .bind("amount", amount).bind("reference", installmentId)
                                    .bind("notes", "Pago cuota " + installmentId + " del préstamo bancario")
                                    .fetch().one())
                            .then(db.sql("UPDATE bank_loans SET status=CASE WHEN NOT EXISTS "
                                    + "(SELECT 1 FROM bank_loan_installments WHERE bank_loan_id=:loan AND status<>'PAID') "
                                    + "THEN 'PAID' ELSE 'ACTIVE' END,updated_at=now() WHERE id=:loan")
                                    .bind("loan", loanId).fetch().rowsUpdated())
                            .then(db.sql("INSERT INTO audit_log(action,entity_type,entity_id,details) "
                                    + "VALUES('CREATE','BANK_LOAN_PAYMENT',:id,:details)")
                                    .bind("id", installmentId).bind("details", "Pago de obligación bancaria por S/ " + amount)
                                    .fetch().rowsUpdated())
                            .thenReturn(Map.of("installment_id", installmentId, "amount", amount, "paid_at", paidAt, "status", "PAID"));
                }));
    }

    public record CreateBankLoanRequest(@NotBlank String lenderName, @NotNull @Positive BigDecimal principal,
                                        @NotNull @Positive Integer installmentCount, @Positive BigDecimal installmentAmount,
                                        Integer paidInstallments,
                                        LocalDate startDate, LocalDate firstDueDate) {}
    public record UpdateBankLoanRequest(@NotBlank String lenderName, @NotNull @Positive BigDecimal principal,
                                        @NotNull @Positive Integer installmentCount, @NotNull @Positive BigDecimal installmentAmount,
                                        LocalDate startDate, LocalDate firstDueDate) {}
    public record UpdateInstallmentRequest(@NotNull LocalDate dueDate) {}
    public record UpdateScheduleRequest(@NotNull LocalDate firstDueDate) {}
    public record PayInstallmentRequest(LocalDate paidAt) {}
}
