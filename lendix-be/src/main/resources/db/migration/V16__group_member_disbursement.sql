ALTER TABLE group_members ADD COLUMN IF NOT EXISTS disbursement_method VARCHAR(30);
ALTER TABLE group_members ADD COLUMN IF NOT EXISTS disbursement_reference VARCHAR(80);
ALTER TABLE group_members ADD COLUMN IF NOT EXISTS disbursed_at TIMESTAMPTZ;
