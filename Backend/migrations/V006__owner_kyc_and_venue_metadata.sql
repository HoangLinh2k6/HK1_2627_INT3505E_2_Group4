-- =============================================================================
-- V006: Owner KYC verification fields & Venue/Court operational metadata
-- =============================================================================
-- Additive, backward-compatible schema migration (all new columns are nullable
-- or have safe defaults so existing rows and older API clients continue to work).

-- 1. Owner Upgrade Requests (Layer 1: Legal & Payout KYC)
ALTER TABLE owner_upgrade_requests
    ADD COLUMN id_card_number VARCHAR(20) NULL COMMENT '12-digit citizen ID (CCCD) for owner verification',
    ADD COLUMN business_license_number VARCHAR(64) NULL COMMENT 'Business registration number or tax ID',
    ADD COLUMN sports_license_number VARCHAR(64) NULL COMMENT 'Optional sports facility eligibility certificate',
    ADD COLUMN bank_name VARCHAR(100) NULL COMMENT 'Payout bank name',
    ADD COLUMN bank_account_number VARCHAR(32) NULL COMMENT 'Payout bank account number (6-20 digits)',
    ADD COLUMN bank_account_holder VARCHAR(120) NULL COMMENT 'Payout bank account holder name';

-- 2. Venues (Layer 2: Geo coordinates & deposit/cancellation policy)
ALTER TABLE venues
    ADD COLUMN latitude DOUBLE NULL COMMENT 'Venue latitude in [-90.0, 90.0]',
    ADD COLUMN longitude DOUBLE NULL COMMENT 'Venue longitude in [-180.0, 180.0]',
    ADD COLUMN deposit_percent INT NULL DEFAULT 0 COMMENT 'Deposit percentage in [0, 100]',
    ADD COLUMN cancellation_policy VARCHAR(1000) NULL COMMENT 'Deposit and cancellation policy text';

-- 3. Courts (Layer 2: Surface type & weekend pricing)
ALTER TABLE courts
    ADD COLUMN surface_type VARCHAR(100) NULL COMMENT 'Court surface type (e.g. Artificial Turf, PVC Mat, Wood)',
    ADD COLUMN weekend_price_per_hour DECIMAL(12, 2) NULL COMMENT 'Optional weekend base price per hour (Sat/Sun, VND)';
