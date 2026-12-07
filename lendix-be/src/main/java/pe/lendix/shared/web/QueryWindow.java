package pe.lendix.shared.web;

/** Bounds user-controlled list queries without changing the response shape. */
public record QueryWindow(int limit, int offset) {
    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 500;

    public QueryWindow {
        if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("El límite debe estar entre 1 y " + MAX_LIMIT);
        if (offset < 0) throw new IllegalArgumentException("El desplazamiento no puede ser negativo");
    }

    public static QueryWindow of(Integer limit, Integer offset) {
        return new QueryWindow(limit == null ? DEFAULT_LIMIT : limit, offset == null ? 0 : offset);
    }
}
