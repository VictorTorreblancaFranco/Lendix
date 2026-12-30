CREATE TABLE IF NOT EXISTS cash_closings (
    closing_date DATE PRIMARY KEY,
    opening_balance NUMERIC(14,2) NOT NULL DEFAULT 0,
    expected_balance NUMERIC(14,2) NOT NULL,
    actual_balance NUMERIC(14,2) NOT NULL,
    difference NUMERIC(14,2) NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
