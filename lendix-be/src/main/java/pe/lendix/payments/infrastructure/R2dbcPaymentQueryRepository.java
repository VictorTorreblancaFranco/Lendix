package pe.lendix.payments.infrastructure;

import java.util.Map;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@Repository
public class R2dbcPaymentQueryRepository {
    private final DatabaseClient db;

    public R2dbcPaymentQueryRepository(DatabaseClient db) {
        this.db = db;
    }

    public Flux<Map<String, Object>> findAll(String customerId, QueryWindow window) {
        String sql = "SELECT p.id AS id,p.id AS payment_id,p.loan_id,p.installment_id,p.paid_at,p.amount,p.principal_paid,p.interest_paid,p.payment_method,p.notes,p.created_at,p.reversed_at,p.reversal_reason,c.id AS customer_id,c.full_name,c.dni,i.due_date,CASE WHEN i.due_date IS NULL THEN 'N/A' WHEN p.paid_at < i.due_date THEN 'ADELANTADO' WHEN p.paid_at = i.due_date THEN 'A_TIEMPO' ELSE 'CON_RETRASO' END AS timeliness FROM payments p JOIN loans l ON l.id=p.loan_id JOIN customers c ON c.id=l.customer_id LEFT JOIN installments i ON i.id=p.installment_id "
                + (customerId.isBlank() ? "" : "WHERE c.id=:customerId ") + "ORDER BY p.paid_at DESC,p.created_at DESC LIMIT :limit OFFSET :offset";
        var query = db.sql(sql);
        if (!customerId.isBlank()) query = query.bind("customerId", UUID.fromString(customerId));
        return query.bind("limit", window.limit()).bind("offset", window.offset()).fetch().all();
    }
}
