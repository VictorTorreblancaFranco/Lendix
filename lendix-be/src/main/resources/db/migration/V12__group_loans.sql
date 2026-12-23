ALTER TABLE customers ADD COLUMN IF NOT EXISTS yape_phone VARCHAR(30);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS plin_phone VARCHAR(30);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS bank_name VARCHAR(120);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS account_type VARCHAR(30);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS account_number VARCHAR(40);
ALTER TABLE customers ADD COLUMN IF NOT EXISTS cci VARCHAR(40);

CREATE TABLE IF NOT EXISTS group_loans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    promoter_name VARCHAR(160) NOT NULL,
    promoter_phone VARCHAR(30),
    term_count INTEGER NOT NULL CHECK (term_count BETWEEN 1 AND 365),
    payment_frequency VARCHAR(20) NOT NULL DEFAULT 'WEEKLY',
    start_date DATE NOT NULL,
    late_fee_1_3 NUMERIC(12,2) NOT NULL DEFAULT 5,
    late_fee_4_5 NUMERIC(12,2) NOT NULL DEFAULT 10,
    late_fee_6_plus NUMERIC(12,2) NOT NULL DEFAULT 15,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT group_loans_status_check CHECK (status IN ('DRAFT','DISBURSED','CLOSED','CANCELLED'))
);

CREATE TABLE IF NOT EXISTS group_members (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    group_id UUID NOT NULL REFERENCES group_loans(id) ON DELETE CASCADE,
    customer_id UUID NOT NULL REFERENCES customers(id),
    member_order INTEGER NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    weekly_due NUMERIC(12,2) NOT NULL CHECK (weekly_due > 0),
    promoter_commission NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (promoter_commission >= 0),
    dni_copy_received BOOLEAN NOT NULL DEFAULT FALSE,
    utility_copy_received BOOLEAN NOT NULL DEFAULT FALSE,
    contract_signed BOOLEAN NOT NULL DEFAULT FALSE,
    disbursed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (group_id, customer_id),
    UNIQUE (group_id, member_order)
);

CREATE TABLE IF NOT EXISTS group_installments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    group_member_id UUID NOT NULL REFERENCES group_members(id) ON DELETE CASCADE,
    installment_number INTEGER NOT NULL,
    due_date DATE NOT NULL,
    amount_due NUMERIC(12,2) NOT NULL,
    amount_paid NUMERIC(12,2) NOT NULL DEFAULT 0,
    late_fee NUMERIC(12,2) NOT NULL DEFAULT 0,
    promoter_commission NUMERIC(12,2) NOT NULL DEFAULT 0,
    paid_at DATE,
    payment_method VARCHAR(20),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    UNIQUE (group_member_id, installment_number),
    CONSTRAINT group_installments_status_check CHECK (status IN ('PENDING','PAID'))
);

CREATE TABLE IF NOT EXISTS group_payments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    group_installment_id UUID NOT NULL REFERENCES group_installments(id) ON DELETE CASCADE,
    amount NUMERIC(12,2) NOT NULL,
    late_fee NUMERIC(12,2) NOT NULL DEFAULT 0,
    promoter_commission NUMERIC(12,2) NOT NULL DEFAULT 0,
    paid_at DATE NOT NULL DEFAULT CURRENT_DATE,
    payment_method VARCHAR(20) NOT NULL DEFAULT 'CASH',
    notes VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_group_members_group ON group_members(group_id, member_order);
CREATE INDEX IF NOT EXISTS idx_group_installments_member_status ON group_installments(group_member_id, status, due_date);
CREATE INDEX IF NOT EXISTS idx_group_payments_paid_at ON group_payments(paid_at DESC);
