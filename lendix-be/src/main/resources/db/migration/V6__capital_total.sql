CREATE TABLE IF NOT EXISTS capital_settings (
    id BOOLEAN PRIMARY KEY DEFAULT TRUE,
    total_capital NUMERIC(14,2) NOT NULL CHECK (total_capital >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO capital_settings(id, total_capital) VALUES (TRUE, 10000.00)
ON CONFLICT (id) DO NOTHING;
