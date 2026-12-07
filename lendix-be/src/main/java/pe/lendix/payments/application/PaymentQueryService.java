package pe.lendix.payments.application;

import java.util.Map;
import org.springframework.stereotype.Service;
import pe.lendix.payments.infrastructure.R2dbcPaymentQueryRepository;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@Service
public class PaymentQueryService {
    private final R2dbcPaymentQueryRepository repository;

    public PaymentQueryService(R2dbcPaymentQueryRepository repository) {
        this.repository = repository;
    }

    public Flux<Map<String, Object>> findAll(String customerId, QueryWindow window) {
        return repository.findAll(customerId, window);
    }

    /** Compatibility entry point for report generation; bounded to protect the API process. */
    public Flux<Map<String, Object>> findAll(String customerId) {
        return findAll(customerId, QueryWindow.of(QueryWindow.MAX_LIMIT, 0));
    }
}
