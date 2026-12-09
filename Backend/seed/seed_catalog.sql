-- =============================================================================
-- Đặt Sân — Comprehensive Idempotent Demo Seed Script
-- =============================================================================
-- Mục đích: Khôi phục đầy đủ dữ liệu mẫu để demo toàn bộ MVP + Add-ons + AI:
--   1. Demo users (lookup OWNER/CUSTOMER đã provision + tạo 3 reviewer mẫu)
--   2. 4 sport_types (Badminton, Football, Pickleball, Tennis)
--   3. 3 venues (Cầu Giấy, Hà Đông, Thanh Xuân) với đầy đủ amenities & image_key
--   4. 7 courts đa dạng môn, sức chứa và mức giá
--   5. 6 venue_addons (RENTAL & CONSUMABLE) + 7 equipment_assets
--   6. 7 bookings (5 COMPLETED, 1 CONFIRMED, 1 PENDING) + 6 payments
--   7. 2 addon_orders + 1 equipment_rental (sẵn sàng upload ảnh & AI Damage Assessment)
--   8. 5 reviews tiếng Việt trên Venue 1 (đủ >= 3 review cho AI Review Summary)
--
-- Cách chạy:
--   1. Khởi động Backend ít nhất 1 lần để Hibernate tạo schema (ddl-auto=update).
--   2. Provision tài khoản OWNER/CUSTOMER thật (xem Backend/README.md).
--   3. Chạy file SQL này (an toàn chạy lại nhiều lần — 100% idempotent).
-- =============================================================================

USE defaultdb;

START TRANSACTION;

-- -----------------------------------------------------------------------------
-- 1. Resolve OWNER / CUSTOMER & seed 3 reviewer accounts
-- -----------------------------------------------------------------------------
-- Ưu tiên lấy OWNER/CUSTOMER đã provision bằng --provision-auth-account;
-- nếu chưa có, tự động tạo tài khoản demo fallback để script không bị lỗi FK.
INSERT INTO users (email, password_hash, full_name, phone, role)
SELECT 'owner@example.test',
       '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy',
       'Chủ Sân Demo', '0901000001', 'OWNER'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE role = 'OWNER');

INSERT INTO users (email, password_hash, full_name, phone, role)
SELECT 'customer@example.test',
       '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy',
       'Khách Hàng Demo', '0901000002', 'CUSTOMER'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE email = 'customer@example.test');

INSERT INTO users (email, password_hash, full_name, phone, role)
SELECT 'reviewer1@datsan.demo',
       '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy',
       'Nguyễn Minh Anh', '0902000001', 'CUSTOMER'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE email = 'reviewer1@datsan.demo');

INSERT INTO users (email, password_hash, full_name, phone, role)
SELECT 'reviewer2@datsan.demo',
       '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy',
       'Trần Quốc Bảo', '0902000002', 'CUSTOMER'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE email = 'reviewer2@datsan.demo');

INSERT INTO users (email, password_hash, full_name, phone, role)
SELECT 'reviewer3@datsan.demo',
       '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy',
       'Lê Thu Hà', '0902000003', 'CUSTOMER'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE email = 'reviewer3@datsan.demo');

SET @owner_id = COALESCE(
    (SELECT id FROM users WHERE email = 'owner@example.test' LIMIT 1),
    (SELECT id FROM users WHERE role = 'OWNER' ORDER BY id LIMIT 1)
);
SET @customer_id = (SELECT id FROM users WHERE email = 'customer@example.test' LIMIT 1);
SET @rev1_id     = (SELECT id FROM users WHERE email = 'reviewer1@datsan.demo' LIMIT 1);
SET @rev2_id     = (SELECT id FROM users WHERE email = 'reviewer2@datsan.demo' LIMIT 1);
SET @rev3_id     = (SELECT id FROM users WHERE email = 'reviewer3@datsan.demo' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 2. Sport types (4 môn thể thao)
-- -----------------------------------------------------------------------------
INSERT INTO sport_types (name)
SELECT 'Badminton' WHERE NOT EXISTS (SELECT 1 FROM sport_types WHERE name = 'Badminton');

INSERT INTO sport_types (name)
SELECT 'Football' WHERE NOT EXISTS (SELECT 1 FROM sport_types WHERE name = 'Football');

INSERT INTO sport_types (name)
SELECT 'Pickleball' WHERE NOT EXISTS (SELECT 1 FROM sport_types WHERE name = 'Pickleball');

INSERT INTO sport_types (name)
SELECT 'Tennis' WHERE NOT EXISTS (SELECT 1 FROM sport_types WHERE name = 'Tennis');

SET @badminton_id  = (SELECT id FROM sport_types WHERE name = 'Badminton' LIMIT 1);
SET @football_id   = (SELECT id FROM sport_types WHERE name = 'Football' LIMIT 1);
SET @pickleball_id = (SELECT id FROM sport_types WHERE name = 'Pickleball' LIMIT 1);
SET @tennis_id     = (SELECT id FROM sport_types WHERE name = 'Tennis' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 3. Venues (3 cơ sở tại Hà Nội)
-- -----------------------------------------------------------------------------
INSERT INTO venues (
    owner_id, name, address, district, city, description,
    open_time, close_time, status, amenities, image_key
)
SELECT
    @owner_id, 'San Cau Long Demo', '123 Đường Xuân Thủy',
    'Cầu Giấy', 'Hà Nội', 'Cụm sân cầu lông thảm PVC tiêu chuẩn thi đấu, đèn LED chống chói, có cho thuê vợt và bán nước.',
    '06:00:00', '22:00:00', 'ACTIVE', 'parking,lights,water,changing', 'pitch-1'
WHERE NOT EXISTS (
    SELECT 1 FROM venues WHERE owner_id = @owner_id AND name = 'San Cau Long Demo'
);

INSERT INTO venues (
    owner_id, name, address, district, city, description,
    open_time, close_time, status, amenities, image_key
)
SELECT
    @owner_id, 'Cụm Sân Bóng Đá Hà Đông', '88 Đường Quang Trung',
    'Hà Đông', 'Hà Nội', 'Sân cỏ nhân tạo chất lượng cao dành cho đội 5 người và 7 người, hệ thống đèn cao áp ban đêm.',
    '05:30:00', '23:00:00', 'ACTIVE', 'parking,lights,water,changing', 'pitch-2'
WHERE NOT EXISTS (
    SELECT 1 FROM venues WHERE owner_id = @owner_id AND name = 'Cụm Sân Bóng Đá Hà Đông'
);

INSERT INTO venues (
    owner_id, name, address, district, city, description,
    open_time, close_time, status, amenities, image_key
)
SELECT
    @owner_id, 'Pickleball & Tennis Thanh Xuân', '45 Đường Lê Văn Lương',
    'Thanh Xuân', 'Hà Nội', 'Tổ hợp sân Pickleball mặt sơn acrylic mới và sân Tennis ngoài trời thoáng mát.',
    '06:00:00', '22:30:00', 'ACTIVE', 'parking,lights,water', 'hero'
WHERE NOT EXISTS (
    SELECT 1 FROM venues WHERE owner_id = @owner_id AND name = 'Pickleball & Tennis Thanh Xuân'
);

SET @venue1_id = (SELECT id FROM venues WHERE owner_id = @owner_id AND name = 'San Cau Long Demo' LIMIT 1);
SET @venue2_id = (SELECT id FROM venues WHERE owner_id = @owner_id AND name = 'Cụm Sân Bóng Đá Hà Đông' LIMIT 1);
SET @venue3_id = (SELECT id FROM venues WHERE owner_id = @owner_id AND name = 'Pickleball & Tennis Thanh Xuân' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 4. Courts (7 sân đa dạng môn & mức giá)
-- -----------------------------------------------------------------------------
-- Venue 1: Cầu lông
INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue1_id, @badminton_id, 'San 1', 150000.00, 'AVAILABLE', 2, 'Sân cầu lông trong nhà, thảm xanh tiêu chuẩn.', 'pitch-1'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue1_id AND name = 'San 1');

INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue1_id, @badminton_id, 'San 2', 150000.00, 'AVAILABLE', 2, 'Sân cầu lông trong nhà, gần quầy lễ tân.', 'pitch-1'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue1_id AND name = 'San 2');

INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue1_id, @badminton_id, 'San VIP 3', 220000.00, 'AVAILABLE', 4, 'Sân cầu lông VIP rộng rãi, có điều hòa và ghế chờ riêng.', 'pitch-2'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue1_id AND name = 'San VIP 3');

-- Venue 2: Bóng đá
INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue2_id, @football_id, 'Sân 5 người A1', 300000.00, 'AVAILABLE', 5, 'Sân cỏ nhân tạo 5 người, lưới mới thay.', 'pitch-2'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue2_id AND name = 'Sân 5 người A1');

INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue2_id, @football_id, 'Sân 7 người B1', 450000.00, 'AVAILABLE', 7, 'Sân cỏ nhân tạo 7 người tiêu chuẩn, thoát nước nhanh.', 'hero'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue2_id AND name = 'Sân 7 người B1');

-- Venue 3: Pickleball & Tennis
INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue3_id, @pickleball_id, 'Sân Pickleball P1', 180000.00, 'AVAILABLE', 4, 'Mặt sân acrylic độ bám tốt, có mái che.', 'hero'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue3_id AND name = 'Sân Pickleball P1');

INSERT INTO courts (venue_id, sport_type_id, name, base_price_per_hour, status, team_size, description, image_key)
SELECT @venue3_id, @tennis_id, 'Sân Tennis T1', 280000.00, 'AVAILABLE', 2, 'Sân cứng ngoài trời, đèn sáng đều buổi tối.', 'pitch-1'
WHERE NOT EXISTS (SELECT 1 FROM courts WHERE venue_id = @venue3_id AND name = 'Sân Tennis T1');

SET @v1_court1 = (SELECT id FROM courts WHERE venue_id = @venue1_id AND name = 'San 1' LIMIT 1);
SET @v1_court2 = (SELECT id FROM courts WHERE venue_id = @venue1_id AND name = 'San 2' LIMIT 1);
SET @v1_court3 = (SELECT id FROM courts WHERE venue_id = @venue1_id AND name = 'San VIP 3' LIMIT 1);
SET @v2_court1 = (SELECT id FROM courts WHERE venue_id = @venue2_id AND name = 'Sân 5 người A1' LIMIT 1);
SET @v2_court2 = (SELECT id FROM courts WHERE venue_id = @venue2_id AND name = 'Sân 7 người B1' LIMIT 1);
SET @v3_court1 = (SELECT id FROM courts WHERE venue_id = @venue3_id AND name = 'Sân Pickleball P1' LIMIT 1);
SET @v3_court2 = (SELECT id FROM courts WHERE venue_id = @venue3_id AND name = 'Sân Tennis T1' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 5. Venue add-ons (6 dịch vụ) & Equipment assets (7 thiết bị vật lý)
-- -----------------------------------------------------------------------------
INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue1_id, 'Thue vot', 'RENTAL', 30000.00, 3, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue1_id AND name = 'Thue vot');

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue1_id, 'Nuoc suoi', 'CONSUMABLE', 10000.00, 50, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue1_id AND name = 'Nuoc suoi');

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue1_id, 'Ống cầu lông Thành Công', 'CONSUMABLE', 45000.00, 20, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue1_id AND name = 'Ống cầu lông Thành Công');

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue2_id, 'Thuê bóng đá số 5', 'RENTAL', 40000.00, 2, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue2_id AND name = 'Thuê bóng đá số 5');

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue2_id, 'Áo bib chia đội', 'CONSUMABLE', 25000.00, 30, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue2_id AND name = 'Áo bib chia đội');

INSERT INTO venue_addons (venue_id, name, kind, unit_price, stock_on_hand, active)
SELECT @venue3_id, 'Thuê vợt Pickleball Carbon', 'RENTAL', 50000.00, 2, TRUE
WHERE NOT EXISTS (SELECT 1 FROM venue_addons WHERE venue_id = @venue3_id AND name = 'Thuê vợt Pickleball Carbon');

SET @v1_racket_addon = (SELECT id FROM venue_addons WHERE venue_id = @venue1_id AND name = 'Thue vot' LIMIT 1);
SET @v1_water_addon  = (SELECT id FROM venue_addons WHERE venue_id = @venue1_id AND name = 'Nuoc suoi' LIMIT 1);
SET @v2_ball_addon   = (SELECT id FROM venue_addons WHERE venue_id = @venue2_id AND name = 'Thuê bóng đá số 5' LIMIT 1);
SET @v3_paddle_addon = (SELECT id FROM venue_addons WHERE venue_id = @venue3_id AND name = 'Thuê vợt Pickleball Carbon' LIMIT 1);

-- Equipment assets
INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue1_id, @v1_racket_addon, 'RACKET-001', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue1_id AND code = 'RACKET-001');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue1_id, @v1_racket_addon, 'RACKET-002', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue1_id AND code = 'RACKET-002');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue1_id, @v1_racket_addon, 'RACKET-003', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue1_id AND code = 'RACKET-003');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue2_id, @v2_ball_addon, 'BALL-001', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue2_id AND code = 'BALL-001');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue2_id, @v2_ball_addon, 'BALL-002', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue2_id AND code = 'BALL-002');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue3_id, @v3_paddle_addon, 'PADDLE-001', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue3_id AND code = 'PADDLE-001');

INSERT INTO equipment_assets (venue_id, addon_id, code, state)
SELECT @venue3_id, @v3_paddle_addon, 'PADDLE-002', 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM equipment_assets WHERE venue_id = @venue3_id AND code = 'PADDLE-002');

SET @racket_001_id = (SELECT id FROM equipment_assets WHERE venue_id = @venue1_id AND code = 'RACKET-001' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 6. Bookings (5 COMPLETED cho reviews + 1 CONFIRMED có rental + 1 PENDING)
-- -----------------------------------------------------------------------------
INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @customer_id, @v1_court1,
    '2026-12-01 18:00:00', '2026-12-01 19:30:00', 225000.00, 'COMPLETED',
    '2026-12-01 17:55:00', '2026-12-01 19:35:00', 'Đánh đôi buổi tối', 'seed-bk-completed-1'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-bk-completed-1');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev1_id, @v1_court1,
    '2026-12-02 19:00:00', '2026-12-02 20:30:00', 225000.00, 'COMPLETED',
    '2026-12-02 18:55:00', '2026-12-02 20:32:00', 'Giao lưu câu lạc bộ', 'seed-bk-completed-2'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-bk-completed-2');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev2_id, @v1_court2,
    '2026-12-03 17:30:00', '2026-12-03 19:00:00', 225000.00, 'COMPLETED',
    '2026-12-03 17:28:00', '2026-12-03 19:05:00', 'Tập cuối giờ làm', 'seed-bk-completed-3'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-bk-completed-3');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev3_id, @v1_court3,
    '2026-12-04 20:00:00', '2026-12-04 21:30:00', 330000.00, 'COMPLETED',
    '2026-12-04 19:55:00', '2026-12-04 21:30:00', 'Đặt sân VIP có điều hòa', 'seed-bk-completed-4'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-bk-completed-4');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev1_id, @v1_court2,
    '2026-12-05 08:00:00', '2026-12-05 09:30:00', 225000.00, 'COMPLETED',
    '2026-12-05 07:55:00', '2026-12-05 09:32:00', 'Chơi sáng cuối tuần', 'seed-bk-completed-5'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-bk-completed-5');

-- Booking CONFIRMED cho demo Add-on / Rental Photo / AI Damage Assessment
INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, note, request_key
)
SELECT
    @customer_id, @v1_court1,
    DATE_ADD(CONCAT(CURDATE(), ' 18:00:00'), INTERVAL 2 DAY),
    DATE_ADD(CONCAT(CURDATE(), ' 19:30:00'), INTERVAL 2 DAY),
    225000.00, 'CONFIRMED',
    NOW(), 'Booking mẫu có thuê vợt để demo ảnh & AI', 'seed-bk-confirmed-rental'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-bk-confirmed-rental');

-- Booking PENDING cho demo chủ sân xác nhận hoặc khách hủy
INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    expires_at, note, request_key
)
SELECT
    @customer_id, @v2_court1,
    DATE_ADD(CONCAT(CURDATE(), ' 19:00:00'), INTERVAL 3 DAY),
    DATE_ADD(CONCAT(CURDATE(), ' 20:30:00'), INTERVAL 3 DAY),
    450000.00, 'PENDING',
    DATE_ADD(NOW(), INTERVAL 2 DAY), 'Đặt sân bóng đá chờ chủ sân xác nhận', 'seed-bk-pending-demo'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-bk-pending-demo');

SET @bk1_id        = (SELECT id FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-bk-completed-1' LIMIT 1);
SET @bk2_id        = (SELECT id FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-bk-completed-2' LIMIT 1);
SET @bk3_id        = (SELECT id FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-bk-completed-3' LIMIT 1);
SET @bk4_id        = (SELECT id FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-bk-completed-4' LIMIT 1);
SET @bk5_id        = (SELECT id FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-bk-completed-5' LIMIT 1);
SET @bk_rental_id  = (SELECT id FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-bk-confirmed-rental' LIMIT 1);

-- -----------------------------------------------------------------------------
-- 7. Payments (5 SUCCEEDED + 1 PENDING)
-- -----------------------------------------------------------------------------
INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk1_id, 225000.00, 'VNPAY', 'SUCCEEDED', 'SEED-VNPAY-001', '2026-12-01 17:50:00', '2026-12-01 17:48:00', 'seed-pay-1'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk1_id AND request_key = 'seed-pay-1');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk2_id, 225000.00, 'MOMO', 'SUCCEEDED', 'SEED-MOMO-002', '2026-12-02 18:45:00', '2026-12-02 18:42:00', 'seed-pay-2'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk2_id AND request_key = 'seed-pay-2');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk3_id, 225000.00, 'CASH', 'SUCCEEDED', 'SEED-CASH-003', '2026-12-03 17:25:00', '2026-12-03 17:25:00', 'seed-pay-3'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk3_id AND request_key = 'seed-pay-3');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk4_id, 330000.00, 'BANK_TRANSFER', 'SUCCEEDED', 'SEED-BANK-004', '2026-12-04 19:40:00', '2026-12-04 19:35:00', 'seed-pay-4'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk4_id AND request_key = 'seed-pay-4');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk5_id, 225000.00, 'VNPAY', 'SUCCEEDED', 'SEED-VNPAY-005', '2026-12-05 07:45:00', '2026-12-05 07:40:00', 'seed-pay-5'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk5_id AND request_key = 'seed-pay-5');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @bk_rental_id, 225000.00, 'VNPAY', 'PENDING', NULL, NULL, NOW(), 'seed-pay-rental-pending'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @bk_rental_id AND request_key = 'seed-pay-rental-pending');

-- -----------------------------------------------------------------------------
-- 8. Addon Orders & Equipment Rental (gắn với booking CONFIRMED mẫu)
-- -----------------------------------------------------------------------------
INSERT INTO addon_orders (
    booking_id, addon_id, request_key, item_name, quantity, unit_price,
    ordered_at, delivered_at, delivered_by
)
SELECT
    @bk_rental_id, @v1_racket_addon, 'seed-order-racket-1', 'Thue vot', 1, 30000.00,
    NOW(), NOW(), @owner_id
WHERE NOT EXISTS (
    SELECT 1 FROM addon_orders WHERE booking_id = @bk_rental_id AND request_key = 'seed-order-racket-1'
);

INSERT INTO addon_orders (
    booking_id, addon_id, request_key, item_name, quantity, unit_price,
    ordered_at, delivered_at, delivered_by
)
SELECT
    @bk_rental_id, @v1_water_addon, 'seed-order-water-1', 'Nuoc suoi', 2, 10000.00,
    NOW(), NOW(), @owner_id
WHERE NOT EXISTS (
    SELECT 1 FROM addon_orders WHERE booking_id = @bk_rental_id AND request_key = 'seed-order-water-1'
);

SET @racket_order_id = (
    SELECT id FROM addon_orders WHERE booking_id = @bk_rental_id AND request_key = 'seed-order-racket-1' LIMIT 1
);

INSERT INTO equipment_rentals (order_id, asset_id, handed_out_at)
SELECT @racket_order_id, @racket_001_id, NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM equipment_rentals WHERE order_id = @racket_order_id AND asset_id = @racket_001_id
);

-- -----------------------------------------------------------------------------
-- 9. Reviews (5 đánh giá cho Venue 1 — đủ >= 3 review cho AI Review Summary)
-- -----------------------------------------------------------------------------
INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT
    @venue1_id, @customer_id, @bk1_id, 5,
    'Thảm sân mới và bám chân tốt, hệ thống đèn LED sáng đều không bị chói mắt. Nhân viên lễ tân hỗ trợ nhận sân rất nhanh.',
    '2026-12-01 20:15:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @bk1_id);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT
    @venue1_id, @rev1_id, @bk2_id, 5,
    'Vị trí ở Cầu Giấy rất dễ tìm, có nước lạnh và dịch vụ thuê vợt tiện lợi. Giá thuê 150k/giờ hợp lý so với chất lượng sân.',
    '2026-12-02 21:10:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @bk2_id);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT
    @venue1_id, @rev2_id, @bk3_id, 4,
    'Sân sạch sẽ, mặt thảm êm và khoảng cách giữa các sân khá thoáng. Tuy nhiên khung 18h-20h hơi đông nên bãi gửi ô tô hơi hẹp.',
    '2026-12-03 19:45:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @bk3_id);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT
    @venue1_id, @rev3_id, @bk4_id, 4,
    'Sân VIP 3 có điều hòa đánh cực đã, không bị bí hơi. Góp ý nhỏ là phòng thay đồ nên lắp thêm móc treo đồ và quạt thông gió.',
    '2026-12-04 22:00:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @bk4_id);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT
    @venue1_id, @rev1_id, @bk5_id, 3,
    'Sáng cuối tuần sân thoáng, chủ sân thân thiện nhưng lúc mình tới quầy nước hết đá lạnh và vợt thuê còn hơi ít lựa chọn.',
    '2026-12-05 10:20:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @bk5_id);

-- -----------------------------------------------------------------------------
-- 10. Completed Bookings + Payments + 4 Reviews cho Venue 2 (Bóng đá Hà Đông)
-- -----------------------------------------------------------------------------
INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @customer_id, @v2_court1,
    '2026-12-01 20:00:00', '2026-12-01 21:30:00', 450000.00, 'COMPLETED',
    '2026-12-01 19:55:00', '2026-12-01 21:35:00', 'Đá giao hữu đội 5 người', 'seed-v2-bk-1'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-v2-bk-1');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev1_id, @v2_court2,
    '2026-12-02 18:30:00', '2026-12-02 20:00:00', 675000.00, 'COMPLETED',
    '2026-12-02 18:25:00', '2026-12-02 20:05:00', 'Đá sân 7 người công ty', 'seed-v2-bk-2'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-v2-bk-2');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev2_id, @v2_court1,
    '2026-12-03 19:00:00', '2026-12-03 20:30:00', 450000.00, 'COMPLETED',
    '2026-12-03 18:55:00', '2026-12-03 20:32:00', 'Tập đội bóng sinh viên', 'seed-v2-bk-3'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-v2-bk-3');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev3_id, @v2_court2,
    '2026-12-04 17:00:00', '2026-12-04 18:30:00', 675000.00, 'COMPLETED',
    '2026-12-04 16:55:00', '2026-12-04 18:30:00', 'Giải phong trào quận', 'seed-v2-bk-4'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-v2-bk-4');

SET @v2_bk1 = (SELECT id FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-v2-bk-1' LIMIT 1);
SET @v2_bk2 = (SELECT id FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-v2-bk-2' LIMIT 1);
SET @v2_bk3 = (SELECT id FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-v2-bk-3' LIMIT 1);
SET @v2_bk4 = (SELECT id FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-v2-bk-4' LIMIT 1);

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v2_bk1, 450000.00, 'VNPAY', 'SUCCEEDED', 'SEED-V2-PAY-1', '2026-12-01 19:45:00', '2026-12-01 19:40:00', 'seed-v2-pay-1'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v2_bk1 AND request_key = 'seed-v2-pay-1');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v2_bk2, 675000.00, 'BANK_TRANSFER', 'SUCCEEDED', 'SEED-V2-PAY-2', '2026-12-02 18:10:00', '2026-12-02 18:05:00', 'seed-v2-pay-2'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v2_bk2 AND request_key = 'seed-v2-pay-2');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v2_bk3, 450000.00, 'CASH', 'SUCCEEDED', 'SEED-V2-PAY-3', '2026-12-03 18:50:00', '2026-12-03 18:50:00', 'seed-v2-pay-3'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v2_bk3 AND request_key = 'seed-v2-pay-3');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v2_bk4, 675000.00, 'MOMO', 'SUCCEEDED', 'SEED-V2-PAY-4', '2026-12-04 16:45:00', '2026-12-04 16:40:00', 'seed-v2-pay-4'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v2_bk4 AND request_key = 'seed-v2-pay-4');

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue2_id, @customer_id, @v2_bk1, 5,
       'Cỏ nhân tạo dày và êm, đèn cao áp buổi tối rất sáng. Có sẵn áo bib và bóng cho thuê nên đi đá rất tiện.',
       '2026-12-01 22:00:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v2_bk1);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue2_id, @rev1_id, @v2_bk2, 4,
       'Sân 7 người rộng, thoát nước nhanh sau mưa. Bãi đỗ xe máy rộng rãi nhưng đường Quang Trung giờ tan tầm hơi kẹt.',
       '2026-12-02 20:45:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v2_bk2);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue2_id, @rev2_id, @v2_bk3, 4,
       'Giá sân hợp lý cho sinh viên, nhân viên mở đèn đúng giờ. Nên bổ sung thêm ghế băng chờ ngoài đường biên.',
       '2026-12-03 21:00:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v2_bk3);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue2_id, @rev3_id, @v2_bk4, 3,
       'Mặt sân ổn và lưới chắn cao nhưng nhà vệ sinh lúc cuối ngày đông khách chưa được dọn kịp.',
       '2026-12-04 19:15:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v2_bk4);

-- -----------------------------------------------------------------------------
-- 11. Completed Bookings + Payments + 4 Reviews cho Venue 3 (Pickleball & Tennis)
-- -----------------------------------------------------------------------------
INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @customer_id, @v3_court1,
    '2026-12-01 07:00:00', '2026-12-01 08:30:00', 270000.00, 'COMPLETED',
    '2026-12-01 06:55:00', '2026-12-01 08:32:00', 'Đánh Pickleball sáng', 'seed-v3-bk-1'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-v3-bk-1');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev1_id, @v3_court1,
    '2026-12-02 17:30:00', '2026-12-02 19:00:00', 270000.00, 'COMPLETED',
    '2026-12-02 17:25:00', '2026-12-02 19:02:00', 'Chơi Pickleball sau giờ làm', 'seed-v3-bk-2'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-v3-bk-2');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev2_id, @v3_court2,
    '2026-12-03 18:00:00', '2026-12-03 19:30:00', 420000.00, 'COMPLETED',
    '2026-12-03 17:55:00', '2026-12-03 19:35:00', 'Tập Tennis buổi tối', 'seed-v3-bk-3'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-v3-bk-3');

INSERT INTO bookings (
    user_id, court_id, start_time, end_time, total_price, status,
    checked_in_at, checked_out_at, note, request_key
)
SELECT
    @rev3_id, @v3_court2,
    '2026-12-04 06:30:00', '2026-12-04 08:00:00', 420000.00, 'COMPLETED',
    '2026-12-04 06:28:00', '2026-12-04 08:00:00', 'Đánh đơn Tennis sáng', 'seed-v3-bk-4'
WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-v3-bk-4');

SET @v3_bk1 = (SELECT id FROM bookings WHERE user_id = @customer_id AND request_key = 'seed-v3-bk-1' LIMIT 1);
SET @v3_bk2 = (SELECT id FROM bookings WHERE user_id = @rev1_id AND request_key = 'seed-v3-bk-2' LIMIT 1);
SET @v3_bk3 = (SELECT id FROM bookings WHERE user_id = @rev2_id AND request_key = 'seed-v3-bk-3' LIMIT 1);
SET @v3_bk4 = (SELECT id FROM bookings WHERE user_id = @rev3_id AND request_key = 'seed-v3-bk-4' LIMIT 1);

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v3_bk1, 270000.00, 'VNPAY', 'SUCCEEDED', 'SEED-V3-PAY-1', '2026-12-01 06:50:00', '2026-12-01 06:45:00', 'seed-v3-pay-1'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v3_bk1 AND request_key = 'seed-v3-pay-1');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v3_bk2, 270000.00, 'MOMO', 'SUCCEEDED', 'SEED-V3-PAY-2', '2026-12-02 17:15:00', '2026-12-02 17:10:00', 'seed-v3-pay-2'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v3_bk2 AND request_key = 'seed-v3-pay-2');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v3_bk3, 420000.00, 'BANK_TRANSFER', 'SUCCEEDED', 'SEED-V3-PAY-3', '2026-12-03 17:45:00', '2026-12-03 17:40:00', 'seed-v3-pay-3'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v3_bk3 AND request_key = 'seed-v3-pay-3');

INSERT INTO payments (booking_id, amount, method, status, transaction_ref, paid_at, created_at, request_key)
SELECT @v3_bk4, 420000.00, 'CASH', 'SUCCEEDED', 'SEED-V3-PAY-4', '2026-12-04 06:25:00', '2026-12-04 06:25:00', 'seed-v3-pay-4'
WHERE NOT EXISTS (SELECT 1 FROM payments WHERE booking_id = @v3_bk4 AND request_key = 'seed-v3-pay-4');

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue3_id, @customer_id, @v3_bk1, 5,
       'Mặt sân Pickleball mới sơn độ bám rất tốt, có mái che nên không sợ nắng gắt. Vợt carbon cho thuê còn rất mới.',
       '2026-12-01 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v3_bk1);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue3_id, @rev1_id, @v3_bk2, 5,
       'Không gian thoáng, vị trí Lê Văn Lương tiện đi lại. Đặt lịch online nhanh và check-in không phải chờ đợi.',
       '2026-12-02 19:30:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v3_bk2);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue3_id, @rev2_id, @v3_bk3, 4,
       'Sân Tennis buổi tối đèn sáng đều, mặt sân phẳng. Tuy nhiên chưa có phòng thay đồ riêng biệt nên hơi bất tiện.',
       '2026-12-03 20:10:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v3_bk3);

INSERT INTO reviews (venue_id, user_id, booking_id, rating, comment, created_at)
SELECT @venue3_id, @rev3_id, @v3_bk4, 3,
       'Sân đẹp nhưng giá khung giờ sáng cao điểm hơi nhỉnh hơn mặt bằng chung, nên có thêm gói combo giờ chơi.',
       '2026-12-04 08:40:00'
WHERE NOT EXISTS (SELECT 1 FROM reviews WHERE booking_id = @v3_bk4);

-- -----------------------------------------------------------------------------
-- 12. Sample Owner Upgrade Request (PENDING — sẵn sàng demo Admin duyệt)
-- -----------------------------------------------------------------------------
INSERT INTO owner_upgrade_requests (user_id, business_name, phone, note, status, created_at)
SELECT @rev3_id, 'CLB Cầu Lông Đống Đa', '0902000003',
       'Sở hữu 3 sân cầu lông trong nhà tại Đống Đa, muốn mở đặt lịch online.',
       'PENDING', NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM owner_upgrade_requests WHERE user_id = @rev3_id AND status = 'PENDING'
);

COMMIT;
