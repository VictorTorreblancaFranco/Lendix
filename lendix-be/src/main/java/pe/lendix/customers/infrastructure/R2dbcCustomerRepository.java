package pe.lendix.customers.infrastructure;

import java.util.Map;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import pe.lendix.customers.web.CustomerRequest;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcCustomerRepository {
    private static final String CUSTOMER_FIELDS = "id,full_name,dni,phone,email,active";
    private final DatabaseClient db;

    public R2dbcCustomerRepository(DatabaseClient db) {
        this.db = db;
    }

    public Flux<Map<String, Object>> findAll(String query, boolean includeInactive, QueryWindow window) {
        String sql = "SELECT c.id, c.full_name, c.dni, c.phone, c.email, c.active, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID'),0) AS paid_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status IN ('PENDING','PARTIAL')),0) AS pending_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) > i.due_date),0) AS late_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) = i.due_date),0) AS on_time_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) < i.due_date),0) AS early_installments "
                + "FROM customers c WHERE " + (includeInactive ? "1=1" : "c.active = true")
                + " AND (lower(c.full_name) LIKE lower(:q) OR c.dni LIKE :q OR c.phone LIKE :q) ORDER BY c.full_name LIMIT :limit OFFSET :offset";
        return db.sql(sql).bind("q", "%" + query.trim() + "%").bind("limit", window.limit()).bind("offset", window.offset()).fetch().all();
    }

    public Mono<Boolean> existsByDni(String dni) {
        return db.sql("SELECT EXISTS(SELECT 1 FROM customers WHERE dni=:dni) AS exists")
                .bind("dni", dni).fetch().one()
                .map(row -> Boolean.TRUE.equals(row.get("exists")));
    }

    public Mono<Map<String, Object>> create(CustomerRequest request) {
        var spec = db.sql("INSERT INTO customers(full_name,dni,phone,email,address,notes) VALUES(:name,:dni,:phone,:email,:address,:notes) RETURNING " + CUSTOMER_FIELDS)
                .bind("name", request.fullName().trim()).bind("dni", request.dni()).bind("phone", request.phone().trim());
        spec = request.email() == null || request.email().isBlank() ? spec.bindNull("email", String.class) : spec.bind("email", request.email().trim());
        spec = request.address() == null ? spec.bindNull("address", String.class) : spec.bind("address", request.address().trim());
        spec = request.notes() == null ? spec.bindNull("notes", String.class) : spec.bind("notes", request.notes().trim());
        return spec.fetch().one();
    }

    public Mono<Map<String, Object>> update(UUID id, CustomerRequest request) {
        var spec = db.sql("UPDATE customers SET full_name=:name, phone=:phone, email=:email, address=:address, notes=:notes, updated_at=now() WHERE id=:id RETURNING " + CUSTOMER_FIELDS)
                .bind("id", id).bind("name", request.fullName().trim()).bind("phone", request.phone().trim());
        spec = request.email() == null || request.email().isBlank() ? spec.bindNull("email", String.class) : spec.bind("email", request.email().trim());
        spec = request.address() == null || request.address().isBlank() ? spec.bindNull("address", String.class) : spec.bind("address", request.address().trim());
        spec = request.notes() == null || request.notes().isBlank() ? spec.bindNull("notes", String.class) : spec.bind("notes", request.notes().trim());
        return spec.fetch().one();
    }

    public Mono<Long> deactivate(UUID id) {
        return db.sql("UPDATE customers SET active=false, updated_at=now() WHERE id=:id")
                .bind("id", id).fetch().rowsUpdated();
    }

    public Mono<Map<String, Object>> restore(UUID id) {
        return db.sql("UPDATE customers SET active=true, updated_at=now() WHERE id=:id RETURNING " + CUSTOMER_FIELDS)
                .bind("id", id).fetch().one();
    }
}
