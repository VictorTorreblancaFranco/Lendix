package pe.lendix.shared.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class QueryWindowTest {
    @Test
    void usesSafeDefaults() {
        var window = QueryWindow.of(null, null);
        assertEquals(QueryWindow.DEFAULT_LIMIT, window.limit());
        assertEquals(0, window.offset());
    }

    @Test
    void rejectsUnboundedOrNegativeQueries() {
        assertThrows(IllegalArgumentException.class, () -> QueryWindow.of(QueryWindow.MAX_LIMIT + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> QueryWindow.of(10, -1));
    }
}
