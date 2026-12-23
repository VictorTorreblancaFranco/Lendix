package pe.lendix.customers.application;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import pe.lendix.customers.infrastructure.R2dbcCustomerRepository;
import pe.lendix.customers.web.CustomerRequest;
import pe.lendix.shared.web.QueryWindow;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class CustomerService {
    private final R2dbcCustomerRepository repository;

    public CustomerService(R2dbcCustomerRepository repository) {
        this.repository = repository;
    }

    public Flux<java.util.Map<String, Object>> findAll(String query, boolean includeInactive, QueryWindow window) {
        return repository.findAll(query, includeInactive, window);
    }

    public Mono<java.util.Map<String, Object>> create(CustomerRequest request) {
        return repository.existsByDni(request.dni())
                .flatMap(exists -> exists
                        ? Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un cliente con ese DNI"))
                        : repository.create(normalize(request)));
    }

    public Mono<java.util.Map<String, Object>> update(UUID id, CustomerRequest request) {
        return repository.update(id, normalize(request))
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente no encontrado")));
    }

    private CustomerRequest normalize(CustomerRequest request) {
        String name = request.fullName()
                .replaceAll("[^\\p{L}\\p{M} '\\-]", "")
                .replaceAll("\\s+", " ")
                .trim();
        return new CustomerRequest(name, request.dni().trim(), request.phone().trim(),
                request.email() == null ? null : request.email().trim(), request.address().trim(), request.addressReference().trim(),
                request.district(), request.street(), request.lot(), request.houseNumber(), request.phoneIsYape(), request.phoneIsPlin(),
                request.alternatePhone(), request.alternateWallet(), request.notes(),
                request.yapePhone(), request.plinPhone(), request.bankName(), request.accountType(),
                request.accountNumber(), request.cci());
    }

    public Mono<Void> deactivate(UUID id) {
        return repository.deactivate(id).then();
    }

    public Mono<java.util.Map<String, Object>> restore(UUID id) {
        return repository.restore(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente no encontrado")));
    }
}
