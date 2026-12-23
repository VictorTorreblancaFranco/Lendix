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
    private static final String CUSTOMER_FIELDS = "id,full_name,dni,phone,email,address,address_reference,district,street,lot,house_number,phone_is_yape,phone_is_plin,alternate_phone,alternate_wallet,notes,yape_phone,plin_phone,bank_name,account_type,account_number,cci,active";
    private final DatabaseClient db;

    public R2dbcCustomerRepository(DatabaseClient db) {
        this.db = db;
    }

    public Flux<Map<String, Object>> findAll(String query, boolean includeInactive, QueryWindow window) {
        String sql = "SELECT c.id, c.full_name, c.dni, c.phone, c.email, c.address, c.address_reference, c.district, c.street, c.lot, c.house_number, c.phone_is_yape, c.phone_is_plin, c.alternate_phone, c.alternate_wallet, c.yape_phone, c.plin_phone, c.bank_name, c.account_type, c.account_number, c.cci, c.active, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID'),0) AS paid_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status IN ('PENDING','PARTIAL')),0) AS pending_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) > i.due_date),0) AS late_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) = i.due_date),0) AS on_time_installments, "
                + "COALESCE((SELECT COUNT(*) FROM installments i JOIN loans l ON l.id=i.loan_id WHERE l.customer_id=c.id AND i.status='PAID' AND (SELECT MAX(p.paid_at) FROM payments p LEFT JOIN payment_allocations pa ON pa.payment_id=p.id WHERE pa.installment_id=i.id OR p.installment_id=i.id) < i.due_date),0) AS early_installments "
                + "FROM customers c WHERE " + (includeInactive ? "1=1" : "c.active = true")
                + " AND (lower(c.full_name) LIKE lower(:q) OR c.dni LIKE :q OR c.phone LIKE :q) ORDER BY c.created_at DESC, c.full_name LIMIT :limit OFFSET :offset";
        return db.sql(sql).bind("q", "%" + query.trim() + "%").bind("limit", window.limit()).bind("offset", window.offset()).fetch().all();
    }

    public Mono<Boolean> existsByDni(String dni) {
        return db.sql("SELECT EXISTS(SELECT 1 FROM customers WHERE dni=:dni) AS exists")
                .bind("dni", dni).fetch().one()
                .map(row -> Boolean.TRUE.equals(row.get("exists")));
    }

    public Mono<Map<String, Object>> create(CustomerRequest request) {
        var spec = db.sql("INSERT INTO customers(full_name,dni,phone,email,address,address_reference,district,street,lot,house_number,phone_is_yape,phone_is_plin,alternate_phone,alternate_wallet,notes,yape_phone,plin_phone,bank_name,account_type,account_number,cci) VALUES(:name,:dni,:phone,:email,:address,:reference,:district,:street,:lot,:house,:phoneYape,:phonePlin,:alternate,:wallet,:notes,:yape,:plin,:bank,:type,:account,:cci) RETURNING " + CUSTOMER_FIELDS)
                .bind("name", request.fullName().trim()).bind("dni", request.dni()).bind("phone", request.phone().trim());
        spec = request.email() == null || request.email().isBlank() ? spec.bindNull("email", String.class) : spec.bind("email", request.email().trim());
        spec = request.address() == null ? spec.bindNull("address", String.class) : spec.bind("address", request.address().trim());
        spec = spec.bind("reference", request.addressReference().trim());
        spec = bindOptional(spec, "district", request.district());
        spec = bindOptional(spec, "street", request.street());
        spec = bindOptional(spec, "lot", request.lot());
        spec = bindOptional(spec, "house", request.houseNumber());
        spec = spec.bind("phoneYape", Boolean.TRUE.equals(request.phoneIsYape())).bind("phonePlin", Boolean.TRUE.equals(request.phoneIsPlin()));
        spec = bindOptional(spec, "alternate", request.alternatePhone());
        spec = bindOptional(spec, "wallet", request.alternateWallet());
        spec = request.notes() == null ? spec.bindNull("notes", String.class) : spec.bind("notes", request.notes().trim());
        spec = bindOptional(spec, "yape", request.yapePhone());
        spec = bindOptional(spec, "plin", request.plinPhone());
        spec = bindOptional(spec, "bank", request.bankName());
        spec = bindOptional(spec, "type", request.accountType());
        spec = bindOptional(spec, "account", request.accountNumber());
        spec = bindOptional(spec, "cci", request.cci());
        return spec.fetch().one();
    }

    public Mono<Map<String, Object>> update(UUID id, CustomerRequest request) {
        var spec = db.sql("UPDATE customers SET full_name=:name, phone=:phone, email=:email, address=:address,address_reference=:reference,district=:district,street=:street,lot=:lot,house_number=:house,phone_is_yape=:phoneYape,phone_is_plin=:phonePlin,alternate_phone=:alternate,alternate_wallet=:wallet, notes=:notes,yape_phone=COALESCE(:yape,yape_phone),plin_phone=COALESCE(:plin,plin_phone),bank_name=:bank,account_type=:type,account_number=:account,cci=:cci, updated_at=now() WHERE id=:id RETURNING " + CUSTOMER_FIELDS)
                .bind("id", id).bind("name", request.fullName().trim()).bind("phone", request.phone().trim());
        spec = request.email() == null || request.email().isBlank() ? spec.bindNull("email", String.class) : spec.bind("email", request.email().trim());
        spec = request.address() == null || request.address().isBlank() ? spec.bindNull("address", String.class) : spec.bind("address", request.address().trim());
        spec = spec.bind("reference", request.addressReference().trim());
        spec = bindOptional(spec, "district", request.district());
        spec = bindOptional(spec, "street", request.street());
        spec = bindOptional(spec, "lot", request.lot());
        spec = bindOptional(spec, "house", request.houseNumber());
        spec = spec.bind("phoneYape", Boolean.TRUE.equals(request.phoneIsYape())).bind("phonePlin", Boolean.TRUE.equals(request.phoneIsPlin()));
        spec = bindOptional(spec, "alternate", request.alternatePhone());
        spec = bindOptional(spec, "wallet", request.alternateWallet());
        spec = request.notes() == null || request.notes().isBlank() ? spec.bindNull("notes", String.class) : spec.bind("notes", request.notes().trim());
        spec = bindOptional(spec, "yape", request.yapePhone());
        spec = bindOptional(spec, "plin", request.plinPhone());
        spec = bindOptional(spec, "bank", request.bankName());
        spec = bindOptional(spec, "type", request.accountType());
        spec = bindOptional(spec, "account", request.accountNumber());
        spec = bindOptional(spec, "cci", request.cci());
        return spec.fetch().one();
    }

    private DatabaseClient.GenericExecuteSpec bindOptional(DatabaseClient.GenericExecuteSpec spec, String name, String value) {
        return value == null || value.isBlank() ? spec.bindNull(name, String.class) : spec.bind(name, value.trim());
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
