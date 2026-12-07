package pe.lendix.loans.application;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.lendix.loans.infrastructure.R2dbcLoanQueryRepository;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@Service
public class LoanQueryService {
    private final R2dbcLoanQueryRepository repository;

    public LoanQueryService(R2dbcLoanQueryRepository repository) {
        this.repository = repository;
    }

    public Flux<Map<String, Object>> findLoans(String status, QueryWindow window) {
        return repository.findLoans(status, window);
    }

    public Flux<Map<String, Object>> findInstallments(UUID loanId) {
        return repository.findInstallments(loanId);
    }

    public Flux<Map<String, Object>> findPayments(UUID loanId) {
        return repository.findPaymentsByLoan(loanId);
    }
}
