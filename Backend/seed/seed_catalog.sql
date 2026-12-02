-- Sample seed data for sport_types, venues, courts, venue_addons, and equipment_assets.
-- Run manually after the schema and a venue OWNER account exist.
-- Replace the database name and owner ID with values from your environment.

USE defaultdb;

-- Find an OWNER ID, then set @owner_id below:
-- SELECT id, email, role FROM users WHERE email = 'owner@example.test';
SET @owner_id = 1;

START TRANSACTION;

-- 1. Sport types
INSERT INTO sport_types (name)
SELECT 'Badminton'
WHERE NOT EXISTS (
    SELECT 1 FROM sport_types WHERE name = 'Badminton'
);

SET @badminton_id = (
    SELECT id FROM sport_types WHERE name = 'Badminton' LIMIT 1
);

-- 2. Venue
INSERT INTO venues (
    owner_id, name, address, district, city, description,
    open_time, close_time, status
)
SELECT
    @owner_id, 'San Cau Long Demo', '123 Duong Demo',
    'Cau Giay', 'Ha Noi', 'Venue mau de thu nghiem',
    '06:00:00', '22:00:00', 'ACTIVE'
WHERE NOT EXISTS (
    SELECT 1
    FROM venues
    WHERE owner_id = @owner_id AND name = 'San Cau Long Demo'
);

SET @venue_id = (
    SELECT id
    FROM venues
    WHERE owner_id = @owner_id AND name = 'San Cau Long Demo'
    LIMIT 1
);

-- 3. Courts
INSERT INTO courts (
    venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description
)
SELECT @venue_id, @badminton_id, 'San 1', 150000.00, 'AVAILABLE', 2, 'San cau long trong nha'
WHERE NOT EXISTS (
    SELECT 1 FROM courts WHERE venue_id = @venue_id AND name = 'San 1'
);

INSERT INTO courts (
    venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description
)
SELECT @venue_id, @badminton_id, 'San 2', 150000.00, 'AVAILABLE', 2, 'San cau long trong nha'
WHERE NOT EXISTS (
    SELECT 1 FROM courts WHERE venue_id = @venue_id AND name = 'San 2'
);

-- 4. Venue add-ons
INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue_id, 'Thue vot', 'RENTAL', 30000.00, 2, TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM venue_addons WHERE venue_id = @venue_id AND name = 'Thue vot'
);

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue_id, 'Nuoc suoi', 'CONSUMABLE', 10000.00, 50, TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM venue_addons WHERE venue_id = @venue_id AND name = 'Nuoc suoi'
);

SET @racket_addon_id = (
    SELECT id
    FROM venue_addons
    WHERE venue_id = @venue_id AND name = 'Thue vot'
    LIMIT 1
);

-- 5. Physical assets belonging to the rental add-on
INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue_id, @racket_addon_id, 'RACKET-001', 'AVAILABLE'
WHERE NOT EXISTS (
    SELECT 1 FROM equipment_assets
    WHERE venue_id = @venue_id AND code = 'RACKET-001'
);

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue_id, @racket_addon_id, 'RACKET-002', 'AVAILABLE'
WHERE NOT EXISTS (
    SELECT 1 FROM equipment_assets
    WHERE venue_id = @venue_id AND code = 'RACKET-002'
);

COMMIT;