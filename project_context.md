# Project Context — Đặt Sân (INT3505E Group 4)

Tài liệu ngữ cảnh kỹ thuật tổng hợp cho 3 thành phần chính của hệ thống đặt sân thể thao trực tuyến **Đặt Sân**: **Backend** (`Backend/`), **CvService** (`CvService/` — microservice Computer Vision độc lập), và **Frontend** (`Frontend/`).

---

## 1. Tổng quan kiến trúc

- **Mô hình nghiệp vụ cốt lõi**: `users → venues → courts → bookings → payments / reviews`, mở rộng thêm `sport_types`, quy trình nâng quyền chủ sân (`owner_upgrade_requests`), hệ thống dịch vụ & thuê dụng cụ (`venue_addons`, `equipment_assets`, `addon_orders`, `equipment_rentals`, `rental_photos`), và các tính năng AI (`venue_review_summaries`, `rental_damage_assessments`, tìm kiếm bằng giọng nói).
- **Giao tiếp**: REST API qua base path `/api/v1`, trả về JSON; lỗi thống nhất theo chuẩn **RFC 9457 Problem Details** (`application/problem+json`).
- **Múi giờ chuẩn**: `Asia/Ho_Chi_Minh` (UTC+7), đơn vị tiền tệ `VND`.
- **Phân quyền (RBAC)**: 3 vai trò `CUSTOMER`, `OWNER`, `ADMIN`.

---

## 2. Backend (`Backend/`)

### 2.1. Công nghệ & Cấu hình chạy
- **Runtime & Framework**: Java 21, Spring Boot `4.1.2` (`spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`), Lombok.
- **Database**: MySQL 8 (`mysql-connector-j`), `spring.jpa.hibernate.ddl-auto=update`.
- **Lưu trữ ảnh thuê dụng cụ**: Cloudinary (upload dạng `authenticated` asset vào folder `rental-photos`, cấu hình qua `CLOUDINARY_URL`).
- **Tích hợp AI**: Hỗ trợ 3 chế độ qua `APP_AI_PROVIDER=stub|live|hybrid`:
  - `stub`: `StubAiProviderClient` (offline demo).
  - `live`: `GeminiAiProviderClient` (xoay vòng nhiều API key qua `ApiKeyRotator`).
  - `hybrid`: `HybridAiProviderClient` gọi `CvDamageClient` (`CvService` cục bộ trên `:8001`, ép `HTTP/1.1`, timeout `5s`, header `X-Internal-Api-Key`) cho đánh giá hư hại dụng cụ; nếu `confidence < 0.75` hoặc lỗi/timeout thì tự động fallback sang `Gemini`/`Stub` (Voice Search & Review Summary ủy quyền thẳng cho fallback provider).
- **Context path & Port**: `/api/v1`, port mặc định `8080` (Docker container mặc định `PORT=10000` với multi-stage build `maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre`).
- **Giới hạn upload**: 5MB/file, 6MB/request (`application.properties`).
- **Biến môi trường chính** (mẫu tại `Backend/.env.example`):
  - DB: `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD` (kết nối `defaultdb?sslMode=REQUIRED`).
  - Auth/CORS: `APP_AUTH_SECURE_COOKIE` (`false` khi chạy HTTP local), `APP_AUTH_ALLOWED_ORIGINS` (VD: `http://localhost:5173,http://127.0.0.1:5173`), `APP_AUTH_COOKIE_PATH` (mặc định `/`).
  - Cloudinary: `CLOUDINARY_URL`, `APP_CLOUDINARY_ASSET_FOLDER`.
  - AI Provider: `APP_AI_PROVIDER` (`stub` | `live` | `hybrid`), `APP_AI_GEMINI_MODEL`, `APP_AI_GEMINI_BASE_URL`, `APP_AI_GEMINI_API_KEYS`, `APP_AI_GEMINI_TIMEOUT_SECONDS`, `APP_AI_GEMINI_MAX_RETRIES`, `APP_AI_CV_BASE_URL`, `APP_AI_CV_TIMEOUT_SECONDS`, `APP_AI_CV_CONFIDENCE_THRESHOLD`, `APP_AI_CV_API_KEY`, `APP_AI_CV_FALLBACK_PROVIDER`.
- **Lệnh chạy, seed & tài liệu**:
  - Chạy local: `.\mvnw.cmd spring-boot:run`
  - Swagger UI: `http://localhost:8080/api/v1/swagger-ui.html` (OpenAPI spec đầy đủ 73 operations tại `src/main/resources/static/openapi.yaml`).
  - Seed dữ liệu mẫu: `Backend/seed/seed_catalog.sql`.
  - Tạo/reset tài khoản `OWNER`/`ADMIN`: chạy kèm `-Dspring-boot.run.arguments=--provision-auth-account` với `AUTH_ACCOUNT_EMAIL`, `AUTH_ACCOUNT_NAME`, `AUTH_ACCOUNT_ROLE`, `AUTH_ACCOUNT_PASSWORD`.
  - Migrate ảnh cũ sang Cloudinary: `-Dspring-boot.run.arguments=--migrate-rental-photos`.

### 2.2. Cấu trúc mã nguồn (`Backend/src/main/java/group4/backend/soa/`)
| Package / Thư mục | Vai trò |
| --- | --- |
| `auth/` | `SecurityConfig`, `BearerFilter`, `AuthController`, `AuthService`, `AuthSession`, `AuthSessionRepository`, `AccessRules`, `AccountProvisioning`, `AuthPrincipal`, `AuthUser`. |
| `ai/` | Tính năng AI tách riêng theo sub-package: `client/` (`AiProviderClient`, `GeminiAiProviderClient`, `StubAiProviderClient`, `CvDamageClient`, `HybridAiProviderClient`, `ApiKeyRotator`), `config/` (`AiProperties`, `AiClientConfiguration`), `controller/` (`VoiceSearchController`, `ReviewSummaryController`, `DamageAssessmentController`), `dto/`, `service/` (`VoiceSearchService`, `ReviewSummaryService`, `DamageAssessmentService`). |
| `config/` | `RequestLoggingFilter` (ghi log request/response), `RateLimitFilter` & `RateLimitProperties` (in-memory Token Bucket rate limiting). |
| `controller/` | 18 REST controllers theo từng tài nguyên (Venues, Courts — gồm Quote Versioning `v1`/`v2` qua `X-API-Version`, Bookings, Payments, Reviews, SportTypes, Users, VenueAddons, BookingAddons, RentalPhotos, `OwnerUpgradeController`, `HealthController`...). |
| `service/` | Xử lý nghiệp vụ: `VenueService`, `VenueSearch`, `CourtService`, `CourtSchedule`, `BookingService`, `BookingHoldExpiry`, `PaymentService`, `ReviewService`, `SportTypeService`, `UserService`, `OwnerUpgradeService`, `AddonService`, `RentalPhotoService`, `CloudinaryRentalPhotos`, `CloudinaryRentalPhotoDownloader`, `RentalPhotoDownloader`, `RentalPhotoMigration`. |
| `repository/` | Spring Data JPA repositories (`User`, `Venue`, `Court`, `Booking`, `Payment`, `Review`, `SportType`, `EquipmentRental`, `RentalPhoto`, `OwnerUpgradeRequest`, `VenueReviewSummary`, `RentalDamageAssessment`) và `AddonStore`. |
| `entity/` | 15 JPA entities + `StringListConverter`. |
| `dto/` | `AddonModels`, `OwnerUpgradeResponse` (masking PII `forApplicant()` vs `forAdmin()`), `QuoteV2Response` và các record/DTO phục vụ request/response. |
| `enums/` | 11 enums định nghĩa trạng thái và phân loại nghiệp vụ. |
| `error/` | `ApiException`, `AiServiceException`, `ApiErrorResponse` (sanitize PII gồm `idcard`, `bankaccount`), `GlobalExceptionHandler` (chuẩn RFC 9457), `Validators`. |
| `Backend/migrations/` | 6 file SQL migration theo nguyên tắc expand-and-contract (`V001` → `V004`, `V005__perf_indexes.sql`, `V006__owner_kyc_and_venue_metadata.sql`). |
| `Backend/seed/` | `seed_catalog.sql` chứa dữ liệu mẫu cơ sở, sân, môn thể thao và dịch vụ. |

### 2.3. Data Model & Enums
- **Entities chính**:
  - `users`: `id`, `email` (unique), `password_hash`, `full_name`, `phone`, `role`.
  - `auth_sessions`: lưu hash của access/refresh token và thời gian hết hạn.
  - `owner_upgrade_requests`: `id`, `user_id`, `business_name`, `phone`, `note`, `status`, `reviewed_by`, `review_note`, `created_at`, `reviewed_at` + nhóm KYC (`V006`): `id_card_number`, `business_license_number`, `sports_license_number`, `bank_name`, `bank_account_number`, `bank_account_holder`.
  - `sport_types`: `id`, `name` (unique).
  - `venues`: `id`, `owner_id`, `name`, `address`, `district`, `city`, `description`, `open_time`, `close_time`, `status`, `amenities` (list string), `image_key` + metadata (`V006`): `latitude`, `longitude`, `deposit_percent`, `cancellation_policy`.
  - `courts`: `id`, `venue_id`, `sport_type_id`, `name`, `base_price_per_hour`, `weekend_price_per_hour` (`V006`), `surface_type` (`V006`), `status`, `team_size`, `description`, `image_key`.
  - `bookings`: `id`, `user_id`, `court_id`, `start_time`, `end_time`, `total_price`, `status`, `expires_at`, `checked_in_at`, `checked_out_at`, `note`, `cancel_reason`, `request_key` (unique theo `user_id, request_key`).
  - `payments`: `id`, `booking_id`, `amount`, `method`, `status`, `transaction_ref`, `paid_at`, `created_at`, `request_key` (unique theo `booking_id, request_key`).
  - `reviews`: `id`, `venue_id`, `user_id`, `booking_id` (unique 1-1), `rating` (1–5), `comment`, `created_at`.
  - `venue_review_summaries`: `venue_id` (PK), `summary_text`, `pros_json`, `cons_json`, `sentiment`, `review_count_snapshot`, `last_review_at`, `created_at`, `updated_at`.
  - `venue_addons`: `id`, `venue_id`, `name`, `kind`, `unit_price`, `stock_on_hand`, `active`.
  - `equipment_assets`: `id`, `venue_id`, `addon_id`, `code` (unique theo `venue_id, code`), `state`.
  - `addon_orders`: `id`, `booking_id`, `addon_id`, `request_key` (unique theo `booking_id, request_key`), `item_name`, `quantity`, `unit_price`, `ordered_at`, `cancelled_at`, `delivered_at`, `delivered_by`.
  - `equipment_rentals`: `id`, `order_id`, `asset_id`, `handed_out_at`, `returned_at`, `returned_by`.
  - `rental_photos`: `id`, `rental_id`, `phase`, `angle`, `content_type`, `image` (legacy nullable), `cloudinary_public_id`, `content_sha256`, `uploaded_at`.
  - `rental_damage_assessments`: `id`, `rental_id` (unique), `condition_status`, `damage_score`, `confidence`, `findings_json`, `recommendation`, `model_name`, `created_at`.
- **Enums**:
  - `Role`: `CUSTOMER`, `OWNER`, `ADMIN`
  - `OwnerRequestStatus`: `PENDING`, `APPROVED`, `REJECTED`
  - `VenueStatus`: `ACTIVE`, `INACTIVE`, `PENDING`
  - `CourtStatus`: `AVAILABLE`, `MAINTENANCE`, `INACTIVE`
  - `BookingStatus`: `PENDING`, `CONFIRMED`, `CANCELLED`, `EXPIRED`, `COMPLETED`
  - `PaymentMethod`: `CASH`, `BANK_TRANSFER`, `MOMO`, `VNPAY`
  - `PaymentStatus`: `PENDING`, `SUCCEEDED`, `FAILED`
  - `AddonKind`: `CONSUMABLE`, `RENTAL`
  - `EquipmentAssetState`: `AVAILABLE`, `MAINTENANCE`, `RETIRED`
  - `RentalPhotoPhase`: `CHECK_IN`, `CHECK_OUT`
  - `RentalPhotoAngle`: `OVERVIEW`, `DETAIL`

### 2.4. Bảo mật & Xác thực
- Stateless session (`SessionCreationPolicy.STATELESS`), xác thực bằng `BearerFilter` đọc header `Authorization: Bearer <accessToken>`.
- **Access token**: sống 15 phút. **Refresh token**: lưu trong cookie `keosan_refresh` (`HttpOnly`, `Secure`, `SameSite=Strict`), sống 7 ngày, tự động rotate khi gọi `POST /auth/refresh`.
- **Phân quyền tầng URL** (`SecurityConfig`) kết hợp **phân quyền tầng tài nguyên** (`AccessRules` — ẩn tài nguyên không có quyền bằng `404 RESOURCE_NOT_FOUND` để tránh rò rỉ thông tin).

### 2.5. Quy tắc nghiệp vụ trọng tâm
- **Lịch & Giá sân**: Chia khung 30 phút tính từ giờ mở cửa theo `Asia/Ho_Chi_Minh`. Khung giờ cao điểm từ `17:00` đến `21:59` cộng thêm `100,000 VND/giờ`. Thứ 7/Chủ nhật tự động dùng `weekendPricePerHour` nếu có cấu hình (fallback về `basePricePerHour` khi `null`). Sân chưa cấu hình `basePricePerHour` vẫn hiển thị nhưng không đặt được. `GET /courts/{courtId}/quote` hỗ trợ versioning `v1` (mặc định, gắn header `Deprecation`/`Sunset`/`Link`) và `v2` (`X-API-Version: 2`).
- **Đặt sân & Idempotency**: Booking mới lấy giá từ server quote, giữ chỗ tối đa 30 phút (hoặc tới giờ bắt đầu chơi). Hỗ trợ header `Idempotency-Key` cho `POST /bookings`, `POST /bookings/{id}/payments`, `POST /bookings/{id}/services`.
- **Thanh toán**: Số tiền cần thanh toán được tính từ `courtTotal + deliveredServicesTotal - paidAmount`. Chủ sân xác nhận nhận tiền (`POST /payments/{id}/confirm`), hai bên có thể hủy giao dịch đang chờ (`POST /payments/{id}/cancel`).
- **Nâng quyền Customer → Owner (kèm KYC & PII Masking)**: `CUSTOMER` gửi yêu cầu kèm tên cơ sở/SĐT/ghi chú và các trường KYC tùy chọn (`idCardNumber`, `businessLicenseNumber`, `sportsLicenseNumber`, `bankName`, `bankAccountNumber`, `bankAccountHolder`) tại `POST /owner-requests`; response cho `CUSTOMER` luôn ẩn PII (`idCardNumberMasked`, `bankAccountNumberMasked`), chỉ `ADMIN` xem đầy đủ khi duyệt (`approve` tự động nâng role lên `OWNER`) hoặc từ chối (`reject`).
- **Dịch vụ & Thuê dụng cụ**:
  1. Owner tạo dịch vụ `CONSUMABLE` (tồn kho) hoặc `RENTAL` (đăng ký mã thiết bị `equipment_assets`).
  2. Customer đặt dịch vụ kèm booking → giữ tồn kho/thiết bị. Có thể hủy order chưa giao.
  3. Owner `check-in` booking trong khung giờ chơi → `deliver` order (chọn `assetIds` với đồ thuê).
  4. Customer chụp/tải lên đủ 4 ảnh cho mỗi thiết bị thuê (`CHECK_IN` & `CHECK_OUT` × `OVERVIEW` & `DETAIL`, JPEG/PNG ≤ 5MB).
  5. Hai bên `check-out` khi đủ 4 ảnh (hoặc check-out ngay nếu không thuê dụng cụ) → hoàn tất booking và trả thiết bị.
- **Tính năng AI**:
  - **Voice Search** (`POST /ai/voice-search`): nhận file audio multipart, chuyển giọng nói thành bộ lọc tìm kiếm sân và trả về danh sách gợi ý.
  - **Venue Review Summary** (`GET /venues/{venueId}/reviews/summary`): tổng hợp ưu/nhược điểm và cảm xúc từ các đánh giá của cơ sở, có cache theo `venue_review_summaries` (UI ẩn khối tóm tắt nếu cơ sở có ít hơn 3 đánh giá).
  - **Rental Damage Assessment** (`POST/GET /equipment-rentals/{rentalId}/damage-assessment`): so sánh ảnh `CHECK_IN` và `CHECK_OUT` của thiết bị thuê để chấm điểm hư hại (`damageScore`, `conditionStatus`, `findings`, `recommendation`), lưu vào `rental_damage_assessments` và hỗ trợ `force=true` để đánh giá lại.

### 2.6. Danh sách REST API Endpoints (prefix `/api/v1`)
| Nhóm | Endpoints | Quyền truy cập |
| --- | --- | --- |
| **Health** | `GET /health` | Public |
| **Auth** | `POST /auth/register`, `/login`, `/refresh`, `/logout` | Public |
| **User** | `GET /users/me`, `PUT /users/me` | Authenticated |
| **Owner Requests** | `POST /owner-requests` (`CUSTOMER`); `GET /owner-requests/me` (Authenticated); `GET /owner-requests`, `POST /owner-requests/{id}/approve`, `POST /owner-requests/{id}/reject` (`ADMIN`) | Theo vai trò |
| **Sport Types** | `GET /sport-types` (Public); `POST`, `PUT /{id}`, `DELETE /{id}` | `ADMIN` (ghi) |
| **Venues** | `GET /venues`, `GET /venues/{id}` (Public); `GET /owner/venues`, `GET /owner/venues/{ownerId}`, `POST /venues`, `PUT /venues/{id}`, `DELETE /venues/{id}` | `OWNER` (quản lý) |
| **Courts** | `GET /courts`, `GET /courts/{id}`, `GET /venues/{venueId}/courts`, `GET /courts/{courtId}/availability`, `GET /courts/{courtId}/quote` (Public); `POST /venues/{venueId}/courts`, `PUT /courts/{id}`, `DELETE /courts/{id}` | `OWNER` (quản lý) |
| **Bookings** | `GET /users/me/bookings` (`CUSTOMER`); `GET /venues/{venueId}/bookings` (`OWNER`); `POST /bookings` (`CUSTOMER`); `GET /bookings/{id}` (`CUSTOMER`/`OWNER`); `POST/PATCH /bookings/{id}/confirm`, `/complete` (`OWNER`); `POST/PATCH /bookings/{id}/cancel` (`CUSTOMER`/`OWNER`) | Theo vai trò & sở hữu |
| **Payments** | `GET /bookings/{bookingId}/payments`, `GET /payments/{id}` (`CUSTOMER`/`OWNER`); `POST /bookings/{bookingId}/payments` (`CUSTOMER`); `POST/PATCH /payments/{id}/confirm` (`OWNER`); `POST/PATCH /payments/{id}/cancel` (`CUSTOMER`/`OWNER`) | Theo vai trò & sở hữu |
| **Reviews** | `GET /reviews`, `GET /venues/{venueId}/reviews` (Public); `POST /venues/{venueId}/reviews`, `PUT /reviews/{id}`, `DELETE /reviews/{id}` | `CUSTOMER` (ghi) |
| **Venue Services** | `GET /venues/{venueId}/services` (Public); `POST`, `PUT /{serviceId}`, `GET/POST /{serviceId}/assets`, `PUT /{serviceId}/assets/{assetId}` | `OWNER` (quản lý) |
| **Booking Services** | `GET /bookings/{bookingId}/services`, `DELETE /bookings/{bookingId}/services/{orderId}`, `POST /bookings/{bookingId}/check-out` (`CUSTOMER`/`OWNER`); `POST /bookings/{bookingId}/services` (`CUSTOMER`); `POST /bookings/{bookingId}/check-in`, `POST /bookings/{bookingId}/services/{orderId}/deliver` (`OWNER`) | Theo vai trò & sở hữu |
| **Rental Photos** | `POST /rentals/{rentalId}/photos` (`CUSTOMER`); `GET /rentals/{rentalId}/photos`, `GET /{photoId}`, `GET /{photoId}/link` (`CUSTOMER`/`OWNER`) | Theo vai trò & sở hữu |
| **AI Features** | `POST /ai/voice-search`, `GET /venues/{venueId}/reviews/summary` (Public); `POST/GET /equipment-rentals/{rentalId}/damage-assessment` (`OWNER`/`ADMIN`) | Theo vai trò |

### 2.7. Kiểm thử Backend (`Backend/src/test/java/group4/backend/soa/`)
- Offline Unit/WebMvc tests (**14 test classes, 80/80 PASS**, JaCoCo Instruction `60.02%`, Branch `38.82%`, Line `59.69%`): `AuthApiTests`, `CourtScheduleTests`, `AddonApiTests`, `AddonServiceTests`, `PaymentAndMetadataApiTests`, `ErrorResponseApiTests`, `CloudinaryRentalPhotosTests`, `OwnerUpgradeApiTests`, `AiFeaturesApiTests`, `AiProviderClientTests`, `HybridAiProviderClientTests`, `SecurityAuditApiTests`, `RateLimitAndSecurityHeadersApiTests`, `QuoteVersioningApiTests`.
- MySQL integration tests: `BookingMysqlTests` (yêu cầu biến môi trường `BOOKING_TEST_MYSQL_URL` với DB bắt đầu bằng `booking_test_`).

---

## 2B. Microservice Computer Vision (`CvService/`)

- **Mục tiêu:** Microservice FastAPI độc lập (cổng mặc định `8001`, non-root `CvService/Dockerfile` trên `python:3.12-slim`) đánh giá hư hại tổng quát (class-agnostic) cho mọi loại dụng cụ thuê từ 4 ảnh (`CHECK_IN`/`CHECK_OUT` × `OVERVIEW`/`DETAIL`), tích hợp với `Backend` qua `APP_AI_PROVIDER=hybrid`.
- **Kiến trúc 2 tầng (`CvService/app/`):**
  1. **Quality Gate (`quality.py`):** Đo Laplacian blur variance & mean brightness trên ảnh gốc trước khi tách nền (hạ mạnh `quality_score < 0.55` khi ảnh mờ/tối/cháy sáng).
  2. **Tầng 1 — Foreground Segmentation (`segmenter.py`):** Dùng `rembg` (`u2netp` ONNX) tách tiền cảnh lên nền xám trung tính `RGB(128,128,128)`, lọc thành phần liên thông nhiễu, tight-crop padding 8% + letterbox vuông (tự fallback center-crop 85% với `seg_score=0.45` nếu mask rỗng/tràn khung).
  3. **Tầng 2 — Siamese ONNX (`siamese_infer.py`, `pipeline.py`):** Chạy `CvService/models/siamese_damage.onnx` (`MobileNetV3-Small` backbone, opset 17, `5.89 MB`) trên 2 cặp `OVERVIEW` (0.4) & `DETAIL` (0.6), trả `modelName="cv-u2net-siamese-v1"`, `conditionStatus` (`INTACT | MINOR_WEAR | DAMAGED | SEVERE_DAMAGE`), `damageScore`, `confidence`, `findings`, `recommendation`.
- **Endpoints (`app/main.py`):** `GET /health` và `POST /internal/v1/damage-assess` (bảo vệ bằng `X-Internal-Api-Key` khi cấu hình `CV_INTERNAL_API_KEY`).
- **Training Pipeline (`CvService/training/`):** `fetch_data.py` (tải & lọc ảnh dụng cụ thật vào `training/data/raw/`, đã gitignore), `dataset_cutpaste.py` (cache `--pre-segment` vào `training/data/segmented/`, sinh cặp CutPaste/vết nứt trong vùng vật thể), `siamese_model.py`, `train_siamese.py` (CUDA AMP, `AdamW` phân tầng LR, `CosineAnnealingLR`, export best checkpoint ONNX + `models/model_meta.json`). Đã huấn luyện trên `1.074` ảnh dụng cụ thể thao thật tách nền (`val_acc = 76.39%`, `val_mae_score = 9.91`).
- **Kiểm thử (`CvService/tests/test_pipeline.py`):** `pytest -v` (**4/4 PASS**).

---

## 3. Frontend (`Frontend/`)

### 3.1. Công nghệ & Cấu trúc Workspace
- **Monorepo npm workspaces**: root `Frontend/package.json` chứa workspace `apps/web` (`@keosan/web`). Yêu cầu Node.js `>=22.12.0`.
- **Thư viện chính**: React `19.1.1`, React Router DOM `7.9.1`, Vite `7.1.7`, `lucide-react` `0.468.0`.
- **Công cụ contract/test**: `@apidevtools/swagger-parser`, `ajv`, `ajv-formats`, `yaml`, `prettier`, Node built-in test runner (`node --test`).
- **Port & Proxy (`apps/web/vite.config.js`)**:
  - Dev server: `http://127.0.0.1:5173`, Preview: `http://127.0.0.1:4173`.
  - Proxy toàn bộ `/api/v1` sang `API_PROXY_TARGET` (mặc định `http://127.0.0.1:8080`).
  - Production trên Cloudflare Pages dùng Pages Function reverse proxy tại `Frontend/functions/api/v1/[[path]].js` (cấu hình trong `Frontend/wrangler.toml`, đọc `BACKEND_ORIGIN`).

### 3.2. Cấu trúc thư mục (`Frontend/`)
```text
Frontend/
├── wrangler.toml                     # Cấu hình deploy Cloudflare Pages
├── functions/api/v1/[[path]].js      # Cloudflare Pages reverse proxy sang BACKEND_ORIGIN
├── apps/web/
│   ├── .env.example                  # Mẫu cấu hình kết nối Backend thật
│   ├── vite.config.js                # Cấu hình Vite + proxy /api/v1
│   ├── public/images/                # Ảnh tĩnh (hero, pitch-1, pitch-2)
│   └── src/
│       ├── App.jsx, main.jsx         # Khai báo router & điểm khởi chạy
│       ├── styles.css, features.css  # CSS toàn cục và CSS tính năng
│       ├── api/
│       │   ├── client.js             # Request wrapper, timeout mặc định 12s (60s cho AI), auto-refresh 401
│       │   ├── backendAdapter.js     # Adapter chuyển đổi dữ liệu giữa UI và Backend Spring Boot
│       │   └── services.js           # Các nhóm hàm gọi API (identity, sport, venue, court, booking, addon, rentalPhoto, payment, review, ai, ownerRequest)
│       ├── context/AuthContext.jsx   # Quản lý phiên đăng nhập, modal Login/Register, auto refresh khi mount
│       ├── hooks/useResource.js      # Hook fetch dữ liệu có AbortController & reload()
│       ├── components/               # Layout, ui, domain, Reviews, BookingServicesSection, OwnerServicesPanel
│       ├── pages/                    # 9 màn hình chính
│       └── mocks/                    # fixtures.js, transport.js (chế độ demo in-memory)
├── packages/
│   ├── contracts/                    # frontend-openapi.{js,json,yaml}
│   └── shared/time.js                # Helper ngày giờ Asia/Ho_Chi_Minh, format tiền VND
├── scripts/                          # export-contract.js, check-contract.js
├── tests/                            # addons-and-client, api-proxy, backend-compat, frontend
└── docs/                             # FRONTEND_HANDOFF.md, MOCK_SCOPE.md, FRONTEND_VERIFICATION.md, ASSETS.md
```

### 3.3. Routing & Các màn hình chính (`apps/web/src/App.jsx`)
| Route | Trang (`pages/`) | Chức năng chính |
| --- | --- | --- |
| `/` | `Explore.jsx` | Tìm kiếm cơ sở theo từ khóa, thành phố, quận/huyện, môn thể thao, số người, giá; tích hợp tìm kiếm bằng giọng nói (AI Voice Search); sắp xếp & phân trang. |
| `/co-so/:id` | `VenueDetail.jsx` | Chi tiết cơ sở, danh sách các sân trực thuộc, tiện ích, đánh giá và tóm tắt đánh giá bằng AI (`Reviews.jsx`, tự động ẩn tóm tắt AI khi có < 3 đánh giá). |
| `/san/:id` | `CourtDetail.jsx` | Xem lịch trống theo ngày, chọn khung giờ (30–180 phút), lấy báo giá và tạo booking. |
| `/lich-dat` | `Bookings.jsx` | Danh sách lịch đặt của khách hàng (`CUSTOMER`). |
| `/lich-dat/:id` | `BookingDetail.jsx` | Chi tiết booking, trạng thái giữ chỗ/xác nhận/hủy/hoàn thành, thanh toán, dịch vụ đi kèm, ảnh thuê dụng cụ & đánh giá hư hại bằng AI (`BookingServicesSection.jsx`). |
| `/tai-khoan` | `Account.jsx` | Xem/cập nhật hồ sơ cá nhân (`fullName`, `phone`), gửi và theo dõi yêu cầu nâng quyền lên `OWNER`, đăng xuất. |
| `/chu-san` | `Owner.jsx` | Quản lý cơ sở, quản lý sân, duyệt/xác nhận/hủy/check-in/check-out booking, quản lý dịch vụ & thiết bị (`OwnerServicesPanel.jsx`). |
| `/quan-tri/mon-the-thao` | `SportsAdmin.jsx` | Quản trị danh mục môn thể thao và duyệt/từ chối yêu cầu nâng quyền `OWNER` (`ADMIN`). |
| `/huong-dan` | `Guide.jsx` | Trang hướng dẫn sử dụng. |

### 3.4. Tầng API, Adapter & Quản lý phiên
- **Chế độ vận hành (`VITE_API_MODE`)**:
  - Giá trị mặc định trong `Frontend/apps/web/src/api/client.js` là `'http'` (`import.meta.env?.VITE_API_MODE || 'http'`). Để chạy chế độ mock in-memory, cần đặt `VITE_API_MODE=mock`.
- **Cơ chế `client.js`**:
  - Lưu `accessToken` trong bộ nhớ JS (không lưu `localStorage`).
  - Tự động gửi `Authorization: Bearer <token>`, xử lý timeout mặc định 12 giây (có thể cấu hình `timeoutMs: 60000` cho các endpoint AI), parse `ETag` và lỗi `ApiError` theo RFC 9457.
  - Khi gặp `401` (với request ngoài `/auth/*`), tự động gọi `POST /auth/refresh` một lần (dùng chung promise `refreshing` để tránh gọi trùng), cập nhật token và retry request; nếu thất bại sẽ phát sự kiện `window` `'session-expired'` để mở lại `LoginModal`.
- **Vai trò của `backendAdapter.js`**:
  - Cầu nối giữa giao diện Frontend và REST API Spring Boot thật: chuyển đổi định dạng `LocalTime`/`LocalDateTime` sang ISO-8601 (`+07:00`), chuẩn hóa cấu trúc phân trang (`data`, `meta`, `links`), chuyển tiếp header `Authorization`, `Idempotency-Key`, `If-Match`, và gửi `credentials: 'include'` cho cookie refresh.
- **Lệnh kiểm tra & build (từ `Frontend/`)**:
  - Chạy dev: `npm run dev`
  - Chạy test: `npm test` (hoặc `npm run test:frontend`)
  - Kiểm tra hợp đồng OpenAPI: `npm run contract:check`
  - Kiểm tra toàn bộ (contract + tests + production build): `npm run check`

---

## 4. Tích hợp Local & CI/CD Triển khai

1. **Cấu hình Backend cho HTTP local** (`Backend/.env` từ `Backend/.env.example`):
   - Đặt `APP_AUTH_SECURE_COOKIE=false` và `APP_AUTH_ALLOWED_ORIGINS=http://127.0.0.1:5173,http://localhost:5173` để trình duyệt nhận và gửi cookie `keosan_refresh` qua Vite proxy.
   - Đặt `APP_AI_PROVIDER=stub` nếu chạy demo offline không cần Gemini API key, hoặc `APP_AI_PROVIDER=live` kèm `APP_AI_GEMINI_API_KEYS`.
2. **Cấu hình Frontend (`Frontend/apps/web/.env.local`)**:
   ```dotenv
   VITE_API_MODE=http
   VITE_API_BASE_URL=/api/v1
   API_PROXY_TARGET=http://127.0.0.1:8080
   ```
3. **Đồng bộ OpenAPI**:
   - Contract chính thức của Backend nằm ở `Backend/src/main/resources/static/openapi.yaml` (73 operations).
   - Contract bàn giao của Frontend nằm ở `Frontend/packages/contracts/frontend-openapi.js` (xuất ra `.yaml`/`.json` bằng `npm run contract:export`).
4. **CI/CD & Production**:
   - **Backend** (`.github/workflows/backend-ci-cd.yml`): chạy offline unit/WebMvc tests (`mvn -B test -Dtest='!BookingMysqlTests,!BackendApplicationTests'`) trên PR/push `main`, sau đó build & push Docker image (`<DOCKERHUB_USERNAME>/datsan-be`) lên Docker Hub và kích hoạt `RENDER_DEPLOY_HOOK`.
   - **Frontend** (`Frontend/wrangler.toml` + `Frontend/functions/api/v1/[[path]].js`): triển khai lên Cloudflare Pages (`datsan-group4`), reverse proxy toàn bộ `/api/v1/*` về `BACKEND_ORIGIN`.
