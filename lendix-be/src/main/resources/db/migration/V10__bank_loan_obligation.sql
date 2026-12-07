CREATE TABLE IF NOT EXISTS bank_loans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    lender_name VARCHAR(160) NOT NULL,
    principal NUMERIC(14,2) NOT NULL CHECK (principal > 0),
    installment_count INTEGER NOT NULL CHECK (installment_count > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','PAID','CANCELLED')),
    start_date DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS bank_loan_installments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    bank_loan_id UUID NOT NULL REFERENCES bank_loans(id) ON DELETE CASCADE,
    installment_number INTEGER NOT NULL CHECK (installment_number > 0),
    due_date DATE NOT NULL,
    amount_due NUMERIC(14,2) NOT NULL CHECK (amount_due > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PAID')),
    paid_at DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (bank_loan_id, installment_number)
);

CREATE INDEX IF NOT EXISTS idx_bank_loan_installments_status_due
    ON bank_loan_installments(bank_loan_id, status, due_date, installment_number);

-- Default obligation requested for the application. The last installment carries
-- the centavo adjustment so the schedule totals exactly S/ 8,000.00.
DO $$
DECLARE
    obligation_id UUID;
    due DATE;
    i INTEGER;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM bank_loans WHERE lender_name = 'Préstamo bancario principal') THEN
        INSERT INTO bank_loans(lender_name, principal, installment_count, start_date)
        VALUES ('Préstamo bancario principal', 8000.00, 24, CURRENT_DATE)
        RETURNING id INTO obligation_id;

        FOR i IN 1..24 LOOP
            due := (CURRENT_DATE + (i || ' month')::interval)::date;
            INSERT INTO bank_loan_installments(bank_loan_id, installment_number, due_date, amount_due)
            VALUES (obligation_id, i, due, CASE WHEN i = 24 THEN 333.41 ELSE 333.33 END);
        END LOOP;
    END IF;
END $$;
