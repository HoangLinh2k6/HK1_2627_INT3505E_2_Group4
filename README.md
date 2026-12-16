# Đặt Sân (Kèo Sân) — Hệ thống Đặt Sân Thể Thao (`HK1_2627_INT3505E_2_Group4`)

Hệ thống quản lý và đặt sân thể thao trực tuyến gồm 3 thành phần chính: **Backend REST API** (Spring Boot, MySQL, Cloudinary, Gemini AI), **CvService** (FastAPI + U2-Net + Siamese ONNX đánh giá hư hại dụng cụ), và **Frontend Web** (React/Vite). Toàn bộ REST API sử dụng prefix `/api/v1`.

---

## Mục lục Tài liệu Nộp bài Tuần 15 (Final Release `v1.0.0`)

| Tài liệu | Nội dung chính | Đường dẫn |
|---|---|---|
| **OpenAPI 3.1.0 Spec** | Đặc tả đầy đủ các endpoint, schema, bảo mật & RFC 9457 (Swagger UI tại `/api/v1/swagger-ui.html`) | [Backend/src/main/resources/static/openapi.yaml](Backend/src/main/resources/static/openapi.yaml) |
| **API Quickstart & Developer Guide** | API as a Product, 3 nhóm use cases, SLI/SLO, hướng dẫn Auth & workflow `curl` đầu-cuối (Login → Venues → Quote v1/v2 → Booking → Payment), ví dụ lỗi RFC 9457 | [docs/API_QUICKSTART.md](docs/API_QUICKSTART.md) |
| **Automated Test & Coverage Report** | Kết quả chạy thật 3 thành phần (**80/80** Backend, **4/4** CvService, **23/23** Frontend + Contract **42 ops**), độ phủ JaCoCo (**60.02%** Instruction / **38.82%** Branch / **59.69%** Line / **62.93%** Method) & Coverage Gap | [docs/TEST_REPORT.md](docs/TEST_REPORT.md) |
| **Performance & Load Test Evidence** | Thực đo tải cục bộ Locust (`10` / `50` / `120 VU`, `0.00%` error rate), phân tích bottleneck `GET /venues`, tối ưu `V005__perf_indexes.sql` + `VenueSearch` fast-path (`p99 -25.0%`, `max -81.3%`) | [docs/PERFORMANCE_EVIDENCE.md](docs/PERFORMANCE_EVIDENCE.md) |
| **API Lifecycle & Security Review** | Kiểm toán OWASP API Top 10, anti-IDOR (`404`), PII masking KYC, Token Bucket Rate Limit, Security Headers, chiến lược Versioning `v1 → v2` (`Deprecation`/`Sunset`/`Link`), CI/CD & Rollback | [docs/API_LIFECYCLE_AND_SECURITY.md](docs/API_LIFECYCLE_AND_SECURITY.md) |

---

## 1. Tổng quan 3 thành phần & Tech Stack

```text
HK1_2627_INT3505E_2_Group4/
├── Backend/                 # Spring Boot 4.1.2 (Java 21) — Core REST API (/api/v1)
│   ├── src/main/java/group4/backend/soa/
│   │   ├── ai/              # HybridAiProviderClient, CvDamageClient, GeminiAiProviderClient, StubAiProviderClient, ApiKeyRotator
│   │   ├── auth/            # SecurityConfig, BearerFilter, AuthService, AuthController, AccessRules
│   │   ├── config/          # RateLimitFilter (Token Bucket), RateLimitProperties, RequestLoggingFilter
│   │   ├── controller/      # Venues, Courts (Quote v1/v2), Bookings, Payments, Reviews, Addons, OwnerUpgrade, Health
│   │   ├── entity/          # JPA Entities (tương thích Aiven MySQL sql_require_primary_key=ON)
│   │   ├── error/           # GlobalExceptionHandler, ApiErrorResponse (RFC 9457), Validators
│   │   ├── repository/      # Spring Data JPA repositories & AddonStore
│   │   └── service/         # VenueSearch (fast-path), BookingService, CourtService, CloudinaryRentalPhotos
│   ├── src/main/resources/static/openapi.yaml   # Đặc tả OpenAPI 3.1.0
│   ├── migrations/          # SQL migrations (V001–V006, gồm V005 perf indexes & V006 KYC/venue metadata)
│   ├── seed/                # Dữ liệu mẫu idempotent (seed_catalog.sql)
│   ├── perf/                # Bộ script load test cục bộ (locustfile.py, seed_perf.py, docker-compose.perf.yml)
│   ├── postman/             # Postman collections & environments (local, cloud)
│   ├── Dockerfile           # Multi-stage build (Maven + Temurin 21 JRE, non-root)
│   └── .env.example         # Mẫu biến môi trường (không commit Backend/.env)
├── CvService/               # Python FastAPI — Dịch vụ CV đánh giá hư hại dụng cụ thuê
│   ├── app/                 # Quality Gate, ForegroundSegmenter (u2netp), SiameseOnnxEvaluator, FastAPI endpoints
│   ├── models/              # Model ONNX đã huấn luyện (siamese_damage.onnx)
│   ├── tests/               # Pytest suite (test_pipeline.py)
│   └── Dockerfile           # Container chạy uvicorn trên cổng 8001
├── Frontend/                # React + Vite 7 — Giao diện Customer / Owner / Admin + Cloudflare Pages proxy
│   ├── apps/web/.env.example
│   └── tests/               # 23 automated tests & OpenAPI contract check
└── docs/                    # Bộ tài liệu nộp bài Tuần 15 & bằng chứng kiểm thử/hiệu năng
```

### Kiến trúc & Design Patterns nổi bật
1. **RFC 9457 Problem Details (`application/problem+json`):** Mọi lỗi 4xx/5xx từ cả `SecurityConfig`, `RateLimitFilter` và `GlobalExceptionHandler` đều dùng chung `ApiErrorResponse`, tự động ẩn giá trị nhạy cảm (`password`, `token`, `idcard`, `bankaccount`, ...) và không rò rỉ stack trace.
2. **Opaque Bearer Token + Refresh Cookie Rotation & 2-Layer RBAC:** Access token 15 phút (`Authorization: Bearer <token>`) + Refresh cookie `keosan_refresh` (`HttpOnly`, `SameSite=Strict`, 7 ngày) xoay vòng tại `POST /api/v1/auth/refresh`; phân quyền URL (`SecurityConfig`, default-deny) kết hợp chống IDOR (`AccessRules` trả `404 RESOURCE_NOT_FOUND`) và PII masking (`OwnerUpgradeResponse.forApplicant` vs `forAdmin`).
3. **Rate Limiting (Token Bucket) & Security Headers:** `RateLimitFilter` phân 3 tầng (`auth: 5/phút`, `ai: 10/phút`, `default: 120/phút`, miễn trừ `/health` & Swagger), trả `429 RATE_LIMIT_EXCEEDED` + `Retry-After`; gắn `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`.
4. **API Versioning (`v1 → v2`) & Idempotency-Key:** `GET /api/v1/courts/{courtId}/quote` hỗ trợ `X-API-Version: 1|2` kèm header `Deprecation`, `Sunset`, `Link` theo chuẩn RFC; `Idempotency-Key` chống trùng giao dịch trên booking và thanh toán.
5. **Hybrid AI/CV & Graceful Degradation:** Chuyển đổi linh hoạt `APP_AI_PROVIDER` giữa `stub`, `live` (Gemini xoay vòng tới 6 API key) và `hybrid` (`CvService` cục bộ trước với ngưỡng `confidence >= 0.75`, tự động fallback khi `low_confidence` hoặc `cv_unavailable`).

---

## 2. Hướng dẫn Cài đặt & Chạy cục bộ từng bước

### Bước 1 — Chuẩn bị môi trường
- **Backend:** JDK **21** (đã có Maven Wrapper `Backend/mvnw.cmd` / `Backend/mvnw`), MySQL **8.x** (local hoặc Aiven Cloud).
- **CvService** *(tùy chọn, cần khi chạy chế độ `APP_AI_PROVIDER=hybrid`)*: Python **3.10+**.
- **Frontend:** Node.js **22.12+** và **npm**.

### Bước 2 — Cấu hình biến môi trường từ `.env.example`
Copy các file mẫu (file `.env` thật đã bị chặn bởi `.gitignore`, **tuyệt đối không commit**):

```powershell
Copy-Item Backend\.env.example Backend\.env
Copy-Item Frontend\apps\web\.env.example Frontend\apps\web\.env.local
```

Chỉnh các nhóm biến chính trong `Backend/.env`:
- **Database:** `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD`
- **Auth & CORS (local HTTP):** `APP_AUTH_SECURE_COOKIE=false`, `APP_AUTH_COOKIE_PATH=/`, `APP_AUTH_ALLOWED_ORIGINS=http://localhost:5173,http://127.0.0.1:5173`
- **Cloudinary (tùy chọn):** `CLOUDINARY_URL`, `APP_CLOUDINARY_ASSET_FOLDER=rental-photos`
- **Chế độ AI (`APP_AI_PROVIDER`):**
  - `stub`: Chạy offline 100%, không cần API key Gemini hay `CvService`, giữ nguyên contract JSON.
  - `live`: Gọi trực tiếp Google Gemini (`APP_AI_GEMINI_API_KEYS`, hỗ trợ nhiều key cách nhau bởi dấu phẩy `,`).
  - `hybrid`: Gọi `CvService` (`APP_AI_CV_BASE_URL=http://127.0.0.1:8001`, `APP_AI_CV_CONFIDENCE_THRESHOLD=0.75`, `APP_AI_CV_API_KEY`) cho đánh giá hư hại dụng cụ; nếu `confidence < 0.75` hoặc `CvService` không sẵn sàng sẽ tự fallback sang `APP_AI_CV_FALLBACK_PROVIDER` (`live` hoặc `stub`).

### Bước 3 — Khởi tạo Database & Seed dữ liệu
1. Khi khởi động `Backend`, Hibernate (`spring.jpa.hibernate.ddl-auto=update`) tự đồng bộ schema bảng.
2. Nạp dữ liệu mẫu idempotent (4 môn thể thao, 3 cơ sở, 7 sân, 6 dịch vụ, 7 thiết bị, 7 booking, 6 payment, 5 review) từ [Backend/seed/seed_catalog.sql](Backend/seed/seed_catalog.sql).
3. *(Tùy chọn cho tối ưu hiệu năng)* Áp dụng chỉ mục trong [Backend/migrations/V005__perf_indexes.sql](Backend/migrations/V005__perf_indexes.sql) và cột KYC/metadata trong `Backend/migrations/V006__*.sql` nếu nâng cấp từ DB cũ.

### Bước 4 — Chạy Backend (`:8080`)
```powershell
cd Backend
.\mvnw.cmd spring-boot:run
```
- Base URL: `http://127.0.0.1:8080/api/v1`
- Health Probe: `http://127.0.0.1:8080/api/v1/health`
- Swagger UI: `http://127.0.0.1:8080/api/v1/swagger-ui.html`

*(Hoặc chạy bằng Docker: `docker build -t datsan-backend:latest Backend` và `docker run --rm -p 8080:8080 --env-file Backend/.env -e PORT=8080 datsan-backend:latest`.)*

### Bước 5 — Chạy CvService (`:8001`, cần khi dùng `APP_AI_PROVIDER=hybrid`)
```powershell
cd CvService
python -m venv .venv
.\.venv\Scripts\pip.exe install -r requirements.txt
.\.venv\Scripts\uvicorn.exe app.main:app --host 127.0.0.1 --port 8001
```
- Health Probe: `http://127.0.0.1:8001/health`
- *(Nếu đặt biến môi trường `CV_INTERNAL_API_KEY` cho `CvService`, đặt trùng giá trị vào `APP_AI_CV_API_KEY` trong `Backend/.env`.)*

### Bước 6 — Chạy Frontend (`:5173`)
```powershell
cd Frontend
npm install
npm run dev
```
- Giao diện Web: `http://127.0.0.1:5173` (Vite proxy tự chuyển tiếp `/api/v1/*` tới `http://127.0.0.1:8080`).

---

## 3. Chạy Automated Tests & Kiểm tra Contract

```powershell
# 1. Backend offline tests (80/80 PASS) + JaCoCo coverage report (60.02% instruction)
cd Backend
.\mvnw.cmd -B test jacoco:report "-Dtest=!BookingMysqlTests,!BackendApplicationTests"

# 2. CvService pytest suite (4/4 PASS)
cd ..\CvService
.\.venv\Scripts\python.exe -m pytest -v

# 3. Frontend unit/adapter tests (23/23 PASS) + OpenAPI contract check (42 operations)
cd ..\Frontend
npm test
npm run contract:check
```

- Báo cáo chi tiết kết quả & Coverage Gap: [docs/TEST_REPORT.md](docs/TEST_REPORT.md)
- Postman collections (local/cloud): `Backend/postman/datsan-week14.postman_collection.json`

---

## 4. Phương án Demo Dự phòng (Fallback Plan)
- **Mất kết nối hoặc hết quota Gemini / `CvService` tạm ngưng:** Đặt `APP_AI_PROVIDER=stub` (hoặc `APP_AI_CV_FALLBACK_PROVIDER=stub` khi ở chế độ `hybrid`). Toàn bộ API AI vẫn trả `200 OK` đúng contract JSON mà không làm gián đoạn luồng đặt sân.
- **Sự cố Cloud (Render):** Chạy cục bộ 3 thành phần theo hướng dẫn Mục 2 và chuyển Postman sang `datsan-local.postman_environment.json`.
