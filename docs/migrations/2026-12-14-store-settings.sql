-- Additive, idempotent migration for admin-controlled store settings (delivery fee toggle).
-- Existing orders keep their recorded delivery_charge column unchanged.

CREATE TABLE IF NOT EXISTS store_settings (
    setting_key VARCHAR(64) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NULL,
    updated_by VARCHAR(255) NULL
);

INSERT INTO store_settings (setting_key, enabled)
VALUES ('delivery_fee_enabled', TRUE)
ON CONFLICT (setting_key) DO NOTHING;
