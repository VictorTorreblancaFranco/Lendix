-- The bank loan has a fixed payment of S/ 685.50 for each of its 24 installments.
-- Only pending installments are changed; paid history remains immutable.
UPDATE bank_loan_installments i
SET amount_due = 685.50
FROM bank_loans l
WHERE l.id = i.bank_loan_id
  AND l.lender_name = 'Préstamo bancario principal'
  AND l.installment_count = 24
  AND i.status = 'PENDING';
