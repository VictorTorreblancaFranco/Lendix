-- Keep persistence states aligned with the domain state machine.
ALTER TABLE loans
    ADD CONSTRAINT loans_status_valid
    CHECK (status IN ('ACTIVE', 'OVERDUE', 'PAID', 'CANCELLED')) NOT VALID;
ALTER TABLE installments
    ADD CONSTRAINT installments_status_valid
    CHECK (status IN ('PENDING', 'PARTIAL', 'PAID')) NOT VALID;
ALTER TABLE payments
    ADD CONSTRAINT payments_amount_components_valid
    CHECK (principal_paid >= 0 AND interest_paid >= 0 AND amount > 0) NOT VALID;
