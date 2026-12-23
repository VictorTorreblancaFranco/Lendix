package pe.lendix.config;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(WebExchangeBindException.class)
    public Mono<Map<String, Object>> validation(WebExchangeBindException exception, ServerWebExchange exchange) {
        var fields = exception.getFieldErrors().stream()
                .collect(java.util.stream.Collectors.toMap(
                        error -> error.getField(),
                        error -> error.getDefaultMessage() == null ? "Valor inválido" : error.getDefaultMessage(),
                        (first, ignored) -> first));
        exchange.getResponse().setStatusCode(HttpStatus.BAD_REQUEST);
        return Mono.just(body(400, "VALIDATION_ERROR", null, exchange, fields));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public Mono<Map<String, Object>> status(ResponseStatusException exception, ServerWebExchange exchange) {
        int status = exception.getStatusCode().value();
        exchange.getResponse().setStatusCode(exception.getStatusCode());
        return Mono.just(body(status, HttpStatus.valueOf(status).getReasonPhrase(), exception.getReason(), exchange, Map.of()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<Map<String, Object>> illegalArgument(IllegalArgumentException exception, ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.BAD_REQUEST);
        return Mono.just(body(400, "BAD_REQUEST", exception.getMessage(), exchange, Map.of()));
    }

    @ExceptionHandler(Exception.class)
    public Mono<Map<String, Object>> unexpected(Exception exception, ServerWebExchange exchange) {
        log.error("Unhandled API error requestId={}", exchange.getAttribute(RequestIdWebFilter.ATTRIBUTE), exception);
        exchange.getResponse().setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
        return Mono.just(body(500, "INTERNAL_SERVER_ERROR", "Ocurrió un error interno. Usa el requestId para soporte.", exchange, Map.of()));
    }

    private Map<String, Object> body(int status, String error, String message, ServerWebExchange exchange, Map<String, ?> extra) {
        var response = new java.util.LinkedHashMap<String, Object>();
        response.put("timestamp", Instant.now());
        response.put("status", status);
        response.put("error", error);
        if (message != null && !message.isBlank()) response.put("message", message);
        var requestId = exchange.getAttribute(RequestIdWebFilter.ATTRIBUTE);
        if (requestId != null) response.put("requestId", requestId);
        extra.forEach(response::put);
        return response;
    }
}
