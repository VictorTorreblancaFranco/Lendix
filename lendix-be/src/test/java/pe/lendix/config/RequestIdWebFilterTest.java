package pe.lendix.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class RequestIdWebFilterTest {
    @Test
    void generatesAndReturnsCorrelationId() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/health").build());
        new RequestIdWebFilter().filter(exchange, ignored -> Mono.empty()).block();

        var requestId = exchange.getResponse().getHeaders().getFirst(RequestIdWebFilter.HEADER);
        assertNotNull(requestId);
        assertEquals(requestId, exchange.getAttribute(RequestIdWebFilter.ATTRIBUTE));
    }

    @Test
    void acceptsSafeIncomingCorrelationId() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").header(RequestIdWebFilter.HEADER, "demo-123456").build());
        new RequestIdWebFilter().filter(exchange, ignored -> Mono.empty()).block();
        assertEquals("demo-123456", exchange.getResponse().getHeaders().getFirst(RequestIdWebFilter.HEADER));
    }
}
