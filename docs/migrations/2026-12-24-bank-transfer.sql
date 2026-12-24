-- Apply to the intended database before deploying bank-transfer checkout.
-- Existing orders retain their original amounts and payment states.
ALTER TABLE orders ADD COLUMN IF NOT EXISTS bank_transfer_discount DOUBLE PRECISION DEFAULT 0;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS bank_transfer_verified_at TIMESTAMP;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS bank_transfer_verified_by VARCHAR(255);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS bank_transfer_reference VARCHAR(160);
