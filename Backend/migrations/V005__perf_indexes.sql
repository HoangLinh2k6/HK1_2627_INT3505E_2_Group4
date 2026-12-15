-- V005: Composite indexes for venue catalog search, court lookup, and booking availability queries.
-- Safe to run on MySQL 8.0+ and MariaDB 10.4+ (utf8mb4 case-insensitive collation).

CREATE INDEX idx_venues_status_city
    ON venues (status, city);

CREATE INDEX idx_venues_status_city_district
    ON venues (status, city, district);

CREATE INDEX idx_courts_venue_status
    ON courts (venue_id, status);

CREATE INDEX idx_booking_court_status_time
    ON bookings (court_id, status, start_time, end_time);
