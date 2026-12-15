# Week 15 Evidence Summary — Security Audit, Coverage & Performance Load Testing

## 1. Backend Automated Tests & JaCoCo Coverage
- Command: `.\mvnw.cmd -B clean test jacoco:report -Dtest='!BookingMysqlTests,!BackendApplicationTests'`
- Result: **69 tests run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`)
- Included OWASP API Top 10 audit suite: `SecurityAuditApiTests` (4/4 pass: BOLA API1, BFLA API5, Broken Auth API2, Input Validation API3/Injection)
- JaCoCo Coverage (146 classes analyzed, archived in `docs/week15/evidence/jacoco/`):
  - **Instruction Coverage**: `59.18%` (`9,095 / 15,369`)
  - **Branch Coverage**: `38.54%` (`622 / 1,614`)
  - **Line Coverage**: `58.16%` (`1,632 / 2,806`)
- Low/uncovered areas (DB-bound services/repositories excluded from offline WebMvcTest suite):
  - `group4.backend.soa.repository` (`0.0%` — `AddonStore`)
  - `group4.backend.soa.service` (`36.2%` instr / `22.2%` branch — `VenueSearch`, `BookingService`, `CourtService`, `VenueService`, `SportTypeService`, `ReviewService`, `UserService`, `RentalPhotoMigration`, `CloudinaryRentalPhotoDownloader`)
  - `group4.backend.soa.controller` (`47.0%` instr — `VenueCourtController`, `VenueReviewController`, `ReviewController`, `SportTypeController`, `BookingAddonController`, `OwnerVenuesController`)
  - `group4.backend.soa.auth.AccountProvisioning` (`0.0%` — CLI provisioning utility)

## 2. Frontend Verification (`npm run check`)
- `npm run contract:check`: Valid — **42 operations** (includes reserved backend-only callback)
- `npm test`: **22/22 tests passed**, 0 failed (`696.86 ms`)
- `npm run build`: Vite 7.3.7 production build succeeded in **2.84 s** (1,616 modules transformed; `dist/assets/index-CbFKgcwq.js` 383.10 kB / 117.57 kB gzip)

## 3. Local Load Test Environment
- Host CPU: 11th Gen Intel Core i5-11400H @ 2.70 GHz (6 cores / 12 logical processors)
- Host RAM: 15.8 GB
- Runtime: Java 21.0.11 (`ms-21.0.11`), Spring Boot 4.1.2, Locust 2.46.0 (Python 3.10.11)
- Local Database: Isolated local MariaDB 10.4.32 (MySQL-wire-compatible) on `127.0.0.1:3307`, database `datsan_perf`, user `perf` (Docker Desktop Linux engine daemon was unavailable in this headless session; `Backend/perf/docker-compose.perf.yml` is provided for `mysql:8.0` on port `3307`). Zero traffic sent to Aiven/Render production.
- Seeded dataset (`Backend/perf/seed_perf.py`): **300 venues**, **900 courts**, **3,000 bookings** across next 30 days, **13 reviews**.

## 4. Load Test Results (`docs/week15/evidence/perf/`)
- `baseline_before.html` / `baseline_before_stats.csv`: 10 users, 30s — 517 reqs, 0.00% fail, 17.77 RPS, p50=10ms, p95=21ms, p99=30ms
- `load_before.html` / `load_before_stats.csv`: 50 users, 60s — 5,366 reqs, 0.00% fail, 90.53 RPS, p50=5ms, p95=13ms, p99=20ms, max=256.13ms (`GET /venues`: p50=10ms, p95=17ms, p99=32ms, max=256.13ms)
- `spike_before.html` / `spike_before_stats.csv`: 120 users, 30s — 6,502 reqs, 0.00% fail, 223.34 RPS, p50=5ms, p95=18ms, p99=61ms, max=88.46ms (`GET /venues`: p50=10ms, p95=32ms, p99=70ms)
- `load_after.html` / `load_after_stats.csv`: 50 users, 60s — 5,376 reqs, 0.00% fail, 90.66 RPS, p50=5ms, p95=12ms (-7.7%), p99=18ms (-10.0%), max=47.78ms (-81.3%) (`GET /venues`: p50=9ms [-10.0%], p95=15ms [-11.8%], p99=24ms [-25.0%], avg=10.17ms [-12.3%], max=47.78ms [-81.3%])

## 5. Bottleneck Diagnosed & Fix Applied
- **Root Cause (`EXPLAIN`)**: `GET /venues?city=Hanoi&page=1&size=12` routed through monolithic `VenueRepository.SEARCH_CANDIDATES` containing `lower(v.city) = :city` and `(:keyword is null or ... or exists (select c.id from Court c ...))`, causing:
  1. Full Table Scan (`type=ALL`) on `venues` for `COUNT(v)` due to missing composite index and non-SARGable `lower()`.
  2. Materialized full table scan of all 900 rows in `courts` (`select_type=MATERIALIZED, type=ALL, rows=900`) plus `Using temporary; Using filesort` on `venues` even when `keyword` was `NULL`.
- **Changes Applied**:
  - `Backend/migrations/V005__perf_indexes.sql` + `@Index` annotations on `Venue.java`, `Court.java`, `Booking.java`: added `idx_venues_status_city (status, city)`, `idx_venues_status_city_district (status, city, district)`, `idx_courts_venue_status (venue_id, status)`, `idx_booking_court_status_time (court_id, status, start_time, end_time)`.
  - `VenueRepository.java`: made `SEARCH_CANDIDATES` SARGable (`v.city = :city`, `v.district = :district`).
  - `VenueSearch.java`: added fast path when `keyword == null` and no court/time filters are present, delegating directly to indexed `findByCityAndStatus`, `findByCityAndDistrictAndStatus`, and `findByStatus` (eliminating the `EXISTS (courts)` subquery and `Using temporary; Using filesort`).
