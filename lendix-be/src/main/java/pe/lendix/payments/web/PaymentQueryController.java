package pe.lendix.payments.web;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.lendix.payments.application.PaymentQueryService;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/v1")
public class PaymentQueryController {
    private final PaymentQueryService service;

    public PaymentQueryController(PaymentQueryService service) {
        this.service = service;
    }

    @GetMapping("/payments")
    public Flux<Map<String, Object>> list(@RequestParam(defaultValue = "") String customerId,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(required = false) Integer offset) {
        return service.findAll(customerId, QueryWindow.of(limit, offset));
    }

    @GetMapping("/customers/{id}/payments")
    public Flux<Map<String, Object>> customerPayments(@PathVariable UUID id,
                                                      @RequestParam(required = false) Integer limit,
                                                      @RequestParam(required = false) Integer offset) {
        return service.findAll(id.toString(), QueryWindow.of(limit, offset));
    }
}
