package pe.lendix.loans.web;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.lendix.loans.application.LoanQueryService;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/v1/loans")
public class LoanQueryController {
    private final LoanQueryService service;

    public LoanQueryController(LoanQueryService service) {
        this.service = service;
    }

    @GetMapping
    public Flux<Map<String, Object>> list(@RequestParam(defaultValue = "") String status,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(required = false) Integer offset) {
        return service.findLoans(status, QueryWindow.of(limit, offset));
    }

    @GetMapping("/{id}/installments")
    public Flux<Map<String, Object>> installments(@PathVariable UUID id) {
        return service.findInstallments(id);
    }

    @GetMapping("/{id}/payments")
    public Flux<Map<String, Object>> payments(@PathVariable UUID id) {
        return service.findPayments(id);
    }
}
