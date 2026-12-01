-- Persist UI catalog/booking metadata in MySQL and complete payment lifecycle tracking.
ALTER TABLE venues
    ADD COLUMN amenities VARCHAR(255) NULL,
    ADD COLUMN image_key VARCHAR(64) NULL;

ALTER TABLE courts
    ADD COLUMN team_size INT NULL,
    ADD COLUMN description TEXT NULL,
    ADD COLUMN image_key VARCHAR(64) NULL;

ALTER TABLE bookings
    ADD COLUMN note VARCHAR(500) NULL,
    ADD COLUMN cancel_reason VARCHAR(300) NULL;

ALTER TABLE payments
    ADD COLUMN status VARCHAR(20) NULL,
    ADD COLUMN request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN created_at DATETIME(6) NULL,
    ADD CONSTRAINT uk_payment_booking_request UNIQUE (booking_id, request_key);

UPDATE payments
SET status = CASE WHEN paid_at IS NOT NULL THEN 'SUCCEEDED' ELSE 'PENDING' END
WHERE status IS NULL;
