package pe.lendix.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final ReactiveAuthenticationManager authenticationManager;
    private final ServerSecurityContextRepository securityContextRepository;

    public AuthController(ReactiveAuthenticationManager authenticationManager,
                          ServerSecurityContextRepository securityContextRepository) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
    }

    @PostMapping("/login")
    public Mono<ResponseEntity<Void>> login(@Valid @RequestBody LoginRequest request, ServerWebExchange exchange) {
        Authentication credentials = UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password());
        return authenticationManager.authenticate(credentials)
                .flatMap(authentication -> {
                    SecurityContext context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(authentication);
                    return securityContextRepository.save(exchange, context)
                            .thenReturn(ResponseEntity.noContent().<Void>build());
                })
                .onErrorResume(AuthenticationException.class,
                        error -> Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).<Void>build()));
    }

    @GetMapping("/csrf")
    public Mono<Map<String, String>> csrf(ServerWebExchange exchange) {
        Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
        return token.map(value -> Map.of("token", value.getToken()));
    }

    @PostMapping("/logout")
    public Mono<ResponseEntity<Void>> logout(ServerWebExchange exchange) {
        SecurityContext emptyContext = SecurityContextHolder.createEmptyContext();
        return securityContextRepository.save(exchange, emptyContext)
                .then(exchange.getSession())
                .flatMap(session -> session.invalidate())
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @GetMapping("/me")
    public Mono<Map<String, String>> me(Authentication authentication) {
        return Mono.just(Map.of("username", authentication.getName()));
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
}
