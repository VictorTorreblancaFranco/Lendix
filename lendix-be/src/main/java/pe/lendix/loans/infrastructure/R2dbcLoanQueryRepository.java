package pe.lendix.loans.infrastructure;

import java.util.Map;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@Repository
public class R2dbcLoanQueryRepository {
    private final DatabaseClient db;

    public R2dbcLoanQueryRepository(DatabaseClient db) {
        this.db = db;
    }

    public Flux<Map<String, Object>> findLoans(String status, QueryWindow window) {
        String sql = "SELECT l.id,l.customer_id,c.full_name,c.dni,l.principal,l.interest_rate,l.rate_period,l.term_count,l.payment_frequency,l.disbursement_date,l.first_due_date,l.status,l.total_due,l.outstanding_principal, "
                + "(SELECT i.due_date FROM installments i WHERE i.loan_id=l.id AND i.status <> 'PAID' ORDER BY i.installment_number LIMIT 1) AS next_due_date, "
                + "(SELECT i.installment_number FROM installments i WHERE i.loan_id=l.id AND i.status <> 'PAID' ORDER BY i.installment_number LIMIT 1) AS next_installment_number, "
                + "(SELECT (i.amount_due - i.amount_paid) FROM installments i WHERE i.loan_id=l.id AND i.status <> 'PAID' ORDER BY i.installment_number LIMIT 1) AS next_payment_amount "
                + "FROM loans l JOIN customers c ON c.id=l.customer_id "
                + (status.isBlank() ? "" : "WHERE l.status=:status ") + "ORDER BY l.created_at DESC LIMIT :limit OFFSET :offset";
        var query = db.sql(sql);
        if (!status.isBlank()) query = query.bind("status", status);
        return query.bind("limit", window.limit()).bind("offset", window.offset()).fetch().all();
    }

    public Flux<Map<String, Object>> findInstallments(UUID loanId) {
        return db.sql("SELECT * FROM installments WHERE loan_id=:id ORDER BY installment_number")
                .bind("id", loanId).fetch().all();
    }

    public Flux<Map<String, Object>> findPaymentsByLoan(UUID loanId) {
        return db.sql("SELECT * FROM payments WHERE loan_id=:id ORDER BY paid_at DESC, created_at DESC")
                .bind("id", loanId).fetch().all();
    }
}
