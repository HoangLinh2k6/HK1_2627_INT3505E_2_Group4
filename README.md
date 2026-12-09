# Đặt Sân — Hệ thống Đặt Sân Thể Thao (HK1_2627_INT3505E_2_Group4)

Hệ thống quản lý và đặt sân thể thao trực tuyến gồm **Backend REST API** (Spring Boot, MySQL, Cloudinary, Gemini AI) và **Frontend Web** (React/Vite). Toàn bộ API sử dụng prefix `/api/v1`.

---

## 1. Cấu trúc thư mục & Tech Stack

```text
HK1_2627_INT3505E_2_Group4/
├── Backend/
│   ├── src/main/java/group4/backend/soa/
│   │   ├── ai/          # AI Client (Gemini/Stub, Key Rotator), 3 AI services & controllers
│   │   ├── auth/        # SecurityConfig, Bearer JWT filter, Refresh rotation, AccessRules
│   │   ├── config/      # RequestLoggingFilter
│   │   ├── controller/  # REST controllers (Venues, Courts, Bookings, Payments, Reviews, Addons, Health)
│   │   ├── entity/      # JPA Entities (tương thích Aiven MySQL sql_require_primary_key=ON)
│   │   ├── error/       # GlobalExceptionHandler, ApiErrorResponse (RFC 9457), Validators
│   │   ├── repository/  # Spring Data JPA repositories & AddonStore
│   │   └── service/     # Business services & CloudinaryRentalPhotos
│   ├── src/main/resources/static/openapi.yaml   # OpenAPI 3.1.0 (68 operations)
│   ├── migrations/      # SQL migration cho schema cũ (V001–V004)
│   ├── seed/            # Dữ liệu mẫu (seed_catalog.sql)
│   ├── postman/         # Postman collections (Week 13, Week 14) & environments (local, cloud)
│   ├── Dockerfile       # Multi-stage build (Maven + Temurin 21 JRE, non-root)
│   └── .env.example     # Mẫu biến môi trường (không commit .env thật)
├── Frontend/            # Ứng dụng web người dùng & chủ sân
└── docs/                # Tài liệu và báo cáo kiểm thử các tuần (Week13, Week14)
```

**Tech Stack Backend:**
- **Java 21**, **Spring Boot 4.1.2**, Spring Security, Spring Data JPA (Hibernate 7)
- **MySQL 8 (Aiven Cloud)** với `sslMode=REQUIRED`
- **Cloudinary** (lưu trữ ảnh thuê dụng cụ dạng `authenticated` + signed URL + kiểm tra SHA-256)
- **Google Gemini (`gemini-3.5-flash-lite`)** qua `RestClient` với cơ chế xoay vòng nhiều API key và chế độ `stub` dự phòng

---

## 2. API Design Patterns đã triển khai

1. **RFC 9457 Problem Details (`application/problem+json`):** Mọi lỗi 4xx/5xx từ cả Spring Security và `GlobalExceptionHandler` đều trả về cấu trúc thống nhất (`type`, `title`, `status`, `detail`, `instance`, `code`, `timestamp`, `errors`), tự động ẩn mật khẩu/giá trị nhạy cảm và không lộ chi tiết SQL/API key.
2. **Idempotency-Key:** Hỗ trợ header `Idempotency-Key` cho luồng tạo booking (`POST /bookings`), tạo thanh toán (`POST /bookings/{id}/payments`) và đặt dịch vụ bổ sung (`POST /bookings/{id}/services`), tránh tạo trùng giao dịch khi retry mạng.
3. **Stateless JWT + Refresh Token Rotation & 2-Layer RBAC:**
   - Access token Bearer (15 phút) + Refresh token lưu trong cookie `HttpOnly` (`keosan_refresh`, xoay vòng khi gọi `POST /auth/refresh`).
   - Phân quyền 2 tầng: tầng URL (`SecurityConfig`) và tầng tài nguyên (`AccessRules`) — non-owner truy cập tài nguyên của người khác trả `404 RESOURCE_NOT_FOUND` để chống IDOR.
4. **Cache-Aside + Snapshot Invalidation & Graceful Degradation (`GET /venues/{venueId}/reviews/summary`):**
   - Lưu cache tóm tắt đánh giá theo snapshot `(reviewCountSnapshot, lastReviewAt)` trong bảng `venue_review_summaries`.
   - Dưới 3 đánh giá trả `INSUFFICIENT_DATA` mà không gọi AI. Khi AI gặp lỗi `503` nhưng DB còn bản cache cũ, hệ thống trả về bản cũ kèm cờ `stale: true`.
5. **Provider Strategy Pattern + Round-Robin Multi-Key Rotation & Stub Fallback:**
   - Interface `AiProviderClient` chuyển đổi linh hoạt giữa `GeminiAiProviderClient` (`APP_AI_PROVIDER=live`) và `StubAiProviderClient` (`APP_AI_PROVIDER=stub`).
   - `ApiKeyRotator` xoay vòng thread-safe qua danh sách API key (`AtomicInteger`), tự động failover khi gặp `429`/`5xx`/timeout và chỉ log `slot X/N` (không bao giờ log raw key).

---

## 3. Cài đặt & Chạy Backend

### Yêu cầu môi trường
- **JDK 21** (Maven đã có sẵn qua Wrapper `Backend/mvnw.cmd` và `Backend/mvnw`)
- **MySQL 8.x** (Aiven Cloud hoặc local)
- **Docker** *(tùy chọn, dùng khi build/chạy container)*

### Cấu hình biến môi trường
Copy file mẫu [Backend/.env.example](Backend/.env.example) thành `Backend/.env` và điền giá trị thực tế (file `.env` đã được chặn bởi `.gitignore`):

```powershell
Copy-Item Backend\.env.example Backend\.env
```

Các nhóm biến chính trong `Backend/.env`:
- **Database:** `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD`
- **Auth & CORS:** `APP_AUTH_SECURE_COOKIE`, `APP_AUTH_COOKIE_PATH`, `APP_AUTH_ALLOWED_ORIGINS`
- **Cloudinary:** `CLOUDINARY_URL`, `APP_CLOUDINARY_ASSET_FOLDER`
- **AI:** `APP_AI_PROVIDER` (`stub` hoặc `live`), `APP_AI_GEMINI_MODEL`, `APP_AI_GEMINI_BASE_URL`, `APP_AI_GEMINI_API_KEYS` (nhiều key phân tách bằng dấu phẩy `,`), `APP_AI_GEMINI_TIMEOUT_SECONDS`, `APP_AI_GEMINI_MAX_RETRIES`

### Database & Seed dữ liệu
- **Schema tự động:** Dự án bật `spring.jpa.hibernate.ddl-auto=update`, Hibernate tự động khởi tạo/cập nhật toàn bộ bảng (bao gồm `venue_review_summaries` và `rental_damage_assessments`) trên Aiven MySQL mà không cần chạy tay SQL migration.
- **Managed schema cũ:** Các file lịch sử nằm tại `Backend/migrations/` (`V001`–`V004`).
- **Dữ liệu mẫu (idempotent):** Nạp đầy đủ dữ liệu demo (4 môn thể thao, 3 cơ sở, 7 sân, 6 dịch vụ, 7 thiết bị, 7 lịch đặt, 6 thanh toán, 1 lượt thuê dụng cụ và 5 đánh giá cho AI Review Summary) từ [Backend/seed/seed_catalog.sql](Backend/seed/seed_catalog.sql).
- **Tạo tài khoản `OWNER` / `ADMIN`:** Xem lệnh `--provision-auth-account` trong [Backend/README.md](Backend/README.md).

### Chạy Local bằng Maven Wrapper
```powershell
cd Backend
.\mvnw.cmd spring-boot:run
```
- Base URL mặc định: `http://localhost:8080/api/v1`
- Health Probe: `GET http://localhost:8080/api/v1/health` → `200 { "status": "UP", "aiProvider": "stub" }`

### Build & Chạy bằng Docker
```powershell
docker build -t datsan-backend:latest Backend
docker run --rm -p 8080:8080 --env-file Backend/.env -e PORT=8080 datsan-backend:latest
```

---

## 4. Cài đặt & Chạy Frontend

### Yêu cầu môi trường
- **Node.js 22.12+** và **npm**

### Cấu hình biến môi trường
Mặc định Frontend kết nối trực tiếp Backend thật (`VITE_API_MODE=http`, proxy `/api/v1` → `http://127.0.0.1:8080`). Copy file mẫu [Frontend/apps/web/.env.example](Frontend/apps/web/.env.example) nếu cần tùy chỉnh:

```powershell
Copy-Item Frontend\apps\web\.env.example Frontend\apps\web\.env.local
```

### Khởi chạy & Kiểm thử Frontend
```powershell
cd Frontend
npm install
npm run dev      # Chạy giao diện tại http://127.0.0.1:5173
```

Chạy kiểm tra contract, toàn bộ automated tests và production build:
```powershell
cd Frontend
npm run check    # Contract check (42 ops) + 22/22 automated tests + Vite build
```

*(Chi tiết kiến trúc và chế độ mock dự phòng xem tại [Frontend/README.md](Frontend/README.md).)*

---

## 5. Tài liệu API & Kiểm thử Backend

- **Swagger UI:** `http://localhost:8080/api/v1/swagger-ui.html`
- **OpenAPI 3.1.0 Spec (68 operations):** [Backend/src/main/resources/static/openapi.yaml](Backend/src/main/resources/static/openapi.yaml)

### Chạy Automated Test Offline & Xem JaCoCo Coverage
```powershell
cd Backend
.\mvnw.cmd clean test '-Dtest=!BookingMysqlTests,!BackendApplicationTests'
```
- Kết quả báo cáo chi tiết: [docs/Week14/Test_Report.md](docs/Week14/Test_Report.md) (**53/53 PASS**).
- Xem báo cáo coverage HTML sau khi chạy lệnh trên tại `Backend/target/site/jacoco/index.html`.
- *(Không chạy `BookingMysqlTests` lên DB Aiven; chỉ chạy test này với DB MySQL local riêng có tiền tố `booking_test_`.)*

### Import & Chạy Postman Collection Tuần 14
1. Import collection [Backend/postman/datsan-week14.postman_collection.json](Backend/postman/datsan-week14.postman_collection.json).
2. Import environment [Backend/postman/datsan-local.postman_environment.json](Backend/postman/datsan-local.postman_environment.json) (local) hoặc [Backend/postman/datsan-cloud.postman_environment.json](Backend/postman/datsan-cloud.postman_environment.json) (cloud).
3. Cập nhật `baseUrl`, tài khoản `CUSTOMER`/`OWNER`, và chọn tệp audio mẫu cho request `3.2 Voice Search`, sau đó chạy bằng Collection Runner.

---

## 6. Phương án Demo Dự phòng (Fallback Plan)

- **Sự cố mạng hoặc hết quota Gemini API:** Đặt `APP_AI_PROVIDER=stub` và khởi động lại Backend. Toàn bộ 3 tính năng AI (`voice-search`, `reviews/summary`, `damage-assessment`) tự động chuyển sang `StubAiProviderClient`, giữ nguyên 100% contract JSON, HTTP status code và dữ liệu tiếng Việt hợp lệ.
- **Sự cố máy chủ Cloud khi demo:** Chạy Backend cục bộ bằng Maven (`.\mvnw.cmd spring-boot:run`) hoặc Docker trỏ thẳng tới DB Aiven thông qua `Backend/.env`, đồng thời chuyển Postman environment sang `datsan-local.postman_environment.json`.
