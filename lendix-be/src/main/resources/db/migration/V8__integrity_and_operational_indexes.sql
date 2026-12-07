-- Operational indexes for dashboard, payment, audit and report read paths.
CREATE INDEX IF NOT EXISTS idx_installments_loan_status_due
    ON installments(loan_id, status, due_date, installment_number);
CREATE INDEX IF NOT EXISTS idx_installments_due_status
    ON installments(due_date, status);
CREATE INDEX IF NOT EXISTS idx_payments_paid_at
    ON payments(paid_at DESC, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_allocations_payment
    ON payment_allocations(payment_id, created_at);
CREATE INDEX IF NOT EXISTS idx_loan_events_loan_created
    ON loan_events(loan_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_log_entity_created
    ON audit_log(entity_type, entity_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_cash_movements_created
    ON cash_movements(created_at DESC);

-- Protect new writes without blocking deployment on legacy rows that may need cleanup.
ALTER TABLE payments
    ADD CONSTRAINT payments_components_not_over_amount
    CHECK (principal_paid + interest_paid <= amount) NOT VALID;
ALTER TABLE installments
    ADD CONSTRAINT installments_paid_not_over_due
    CHECK (amount_paid <= amount_due) NOT VALID;
ALTER TABLE installments
    ADD CONSTRAINT installments_components_not_over_paid
    CHECK (principal_paid + interest_paid <= amount_paid) NOT VALID;
