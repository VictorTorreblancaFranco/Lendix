package pe.lendix.config;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(WebExchangeBindException.class)
    public Mono<Map<String, Object>> validation(WebExchangeBindException exception) {
        var fields = exception.getFieldErrors().stream()
                .collect(java.util.stream.Collectors.toMap(
                        error -> error.getField(),
                        error -> error.getDefaultMessage() == null ? "Valor inválido" : error.getDefaultMessage(),
                        (first, ignored) -> first));
        return Mono.just(Map.of("timestamp", Instant.now(), "status", 400, "error", "VALIDATION_ERROR", "fields", fields));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public Mono<Map<String, Object>> status(ResponseStatusException exception) {
        int status = exception.getStatusCode().value();
        return Mono.just(Map.of("timestamp", Instant.now(), "status", status,
                "error", HttpStatus.valueOf(status).getReasonPhrase(),
                "message", exception.getReason() == null ? "Request inválido" : exception.getReason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<Map<String, Object>> illegalArgument(IllegalArgumentException exception) {
        return Mono.just(Map.of("timestamp", Instant.now(), "status", 400,
                "error", "BAD_REQUEST", "message", exception.getMessage() == null ? "Request inválido" : exception.getMessage()));
    }
}
