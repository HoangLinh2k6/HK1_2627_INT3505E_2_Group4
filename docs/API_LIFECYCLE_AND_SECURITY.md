# Quản lý Vòng đời API & Đánh giá Bảo mật (`API_LIFECYCLE_AND_SECURITY`) — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Phạm vi:** Đánh giá bảo mật kiến trúc API (OWASP API Security Top 10), dẫn chiếu trực tiếp các lớp bảo vệ & bộ kiểm thử tự động trong mã nguồn, cùng kế hoạch quản lý vòng đời API (Versioning, Deprecation/Sunset, CI/CD Release, Vận hành & Rollback).

---

## Phần A — Đánh giá Bảo mật API (Security Review)

### A.1. Tổng hợp các lớp bảo vệ đã triển khai

| Lớp bảo vệ | Mã nguồn cài đặt | Cơ chế hoạt động thực tế trong code | Test class xác minh |
|---|---|---|---|
| **1. Authentication & Session Security** | `SecurityConfig`, `SecurityConfig.BearerFilter`, `AuthService`, `AuthController` | - `SessionCreationPolicy.STATELESS`, tắt `formLogin`/`httpBasic`.<br>- Mật khẩu băm bằng `BCryptPasswordEncoder`; chống timing attack khi đăng nhập bằng `dummyHash`.<br>- Access token ngẫu nhiên 43 ký tự Base64URL (`SecureRandom`), TTL **15 phút**, lưu SHA-256 hash trong DB.<br>- Refresh cookie `keosan_refresh` (`HttpOnly`, `SameSite=Strict`, `Secure=true` mặc định, TTL **7 ngày**), xoay vòng token (rotation) mỗi lần `POST /auth/refresh` và kiểm tra `Origin` + `Sec-Fetch-Site` chống CSRF (`ORIGIN_NOT_ALLOWED`).<br>- Khi thiếu/sai Bearer token trả `401` chuẩn RFC 9457 (`AUTHENTICATION_REQUIRED`, `INVALID_ACCESS_TOKEN`, `INVALID_AUTH_HEADER`) kèm header `WWW-Authenticate`. | `AuthApiTests` (`5/5 PASS`), `SecurityAuditApiTests` (`4/4 PASS`) |
| **2. RBAC & Resource-level Anti-IDOR (BOLA/BFLA)** | `SecurityConfig` (`authorizeHttpRequests`), `AccessRules` | - **Default-deny:** kết thúc chuỗi phân quyền bằng `.anyRequest().denyAll()`.<br>- **RBAC theo endpoint:** tách bạch `CUSTOMER`, `OWNER`, `ADMIN` (sai vai trò trả `403 ACCESS_DENIED`).<br>- **Chống IDOR/BOLA ở tầng nghiệp vụ (`AccessRules`):** `requireBookingAccess`, `requireBookingOwner`, `requireCustomerBooking`, `requireOwner`, `requireOwnerOrAdmin`, `requireVisible`. Khi không có quyền sở hữu tài nguyên, hệ thống trả **`404 RESOURCE_NOT_FOUND`** (*resource hiding*) thay vì `403` để tránh lộ sự tồn tại của ID. | `SecurityAuditApiTests`, `AuthApiTests`, `OwnerUpgradeApiTests` |
| **3. Input Validation & Error Sanitization** | `GlobalExceptionHandler`, `ApiErrorResponse`, `Validators`, `@Valid` | - Kiểm tra chặt dữ liệu đầu vào (email, phone `0[0-9]{9}`, mật khẩu 8–72 ký tự, khung giờ đặt sân, phương thức thanh toán, `Idempotency-Key` khớp `[A-Za-z0-9._:-]{1,64}`).<br>- Mọi lỗi đều đi qua `GlobalExceptionHandler` trả `application/problem+json` (RFC 9457), **không rò rỉ stack trace**.<br>- `ApiErrorResponse.FieldError.sanitize(...)` tự động ẩn `rejectedValue` với mọi trường chứa từ khóa nhạy cảm (`password`, `secret`, `token`, `authorization`, `cookie`, `credential`, `idcard`, `bankaccount`) và cắt ngắn chuỗi > 100 ký tự. | `ErrorResponseApiTests` (`9/9 PASS`), `SecurityAuditApiTests`, `OwnerUpgradeApiTests` |
| **4. PII Masking theo vai trò** | `OwnerUpgradeResponse` (`forApplicant` vs `forAdmin`) | - `OwnerUpgradeResponse.forApplicant(...)`: ẩn hoàn toàn `idCardNumber` & `bankAccountNumber` (`null`, không xuất JSON nhờ `@JsonInclude(NON_NULL)`), chỉ trả bản che 4 số cuối `idCardNumberMasked` / `bankAccountNumberMasked` qua `maskTrailingFour(...)` (ví dụ `********9012`).<br>- `OwnerUpgradeResponse.forAdmin(...)`: chỉ cấp quyền `ADMIN` xem đủ CCCD/STK khi duyệt KYC (`GET /owner-requests`). | `OwnerUpgradeApiTests` (`9/9 PASS`) |
| **5. Rate Limiting (Token Bucket)** | `RateLimitFilter`, `RateLimitProperties` | - Chạy ngay sau `BearerFilter` trong `SecurityFilterChain`.<br>- Phân 3 tầng giới hạn cấu hình trong `application.properties`:<br>  • **AUTH** (`POST /auth/login`, `POST /auth/register`): **5 req/phút** theo IP (`auth:ip:<ip>`).<br>  • **AI** (`/ai/**`, `/equipment-rentals/*/damage-assessment`): **10 req/phút** theo `userId` hoặc IP.<br>  • **DEFAULT** (các endpoint còn lại): **120 req/phút** theo `userId` hoặc IP.<br>- Miễn trừ `OPTIONS`, `/health`, `/swagger-ui/**`, `/openapi.yaml`, `/v3/api-docs/**`.<br>- Trả đầy đủ header `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`; khi vượt ngưỡng trả `429 RATE_LIMIT_EXCEEDED` (`application/problem+json`) kèm `Retry-After`. | `RateLimitAndSecurityHeadersApiTests` (`3/3 PASS`) |
| **6. Security Headers** | `SecurityConfig` (`headers(...)`) | - `X-Content-Type-Options: nosniff`<br>- `X-Frame-Options: DENY`<br>- `Referrer-Policy: no-referrer`<br>- `Cache-Control: no-store` cho các endpoint chứa thông tin nhạy cảm (`/users/me`, `/auth`, `/auth/**`). | `RateLimitAndSecurityHeadersApiTests` |
| **7. Request Logging & Audit Trail** | `RequestLoggingFilter` | - `@Order(Ordered.HIGHEST_PRECEDENCE)` ghi nhận mọi request đi qua hệ thống (`method`, `path`, `status`, `durationMs`).<br>- Phân mức log theo HTTP status: `>= 500` ghi `ERROR`, `>= 400` ghi `WARN`, còn lại ghi `INFO` — không log body hay header `Authorization`/`Cookie`. | Xác minh trong log chạy `SecurityAuditApiTests` & toàn bộ `@WebMvcTest` |

### A.2. Minh họa kịch bản kiểm thử bảo mật đã xác minh tự động

1. **Chống truy cập chéo dữ liệu (IDOR / BOLA — OWASP API1)** — `SecurityAuditApiTests.bolaPreventsCustomerAFromViewingOrCancellingCustomerBBooking`:
   - `Customer A` (`userId=101`) dùng Bearer token hợp lệ gọi `GET /bookings/55` và `POST /bookings/55/cancel` (booking `#55` thuộc `Customer B`, `userId=102`).
   - **Kết quả thực tế đã verify:** Cả hai request đều bị chặn với **`404 Not Found`** (`application/problem+json`, `code = "RESOURCE_NOT_FOUND"`), và `bookingService.cancelBooking(...)` **không bao giờ được gọi** (`verify(..., never())`).
2. **Chống leo thang đặc quyền theo chức năng (BFLA — OWASP API5)** — `SecurityAuditApiTests.bflaBlocksCustomerFromAdminAndOwnerOnlyEndpoints`:
   - `Customer A` gọi `POST /sport-types` (chỉ `ADMIN`) và `POST /venues` (chỉ `OWNER`).
   - **Kết quả thực tế đã verify:** Bị chặn tại `SecurityConfig` với **`403 Forbidden`** (`code = "ACCESS_DENIED"`).
3. **Chống xác thực lỗi (Broken Auth — OWASP API2)** — `SecurityAuditApiTests.brokenAuthRejectsMissingAndInvalidBearerTokens`:
   - Gọi `GET /users/me`, `POST /bookings` không có token → **`401 AUTHENTICATION_REQUIRED`**; gửi `Bearer invalid-token` → **`401 INVALID_ACCESS_TOKEN`**.
4. **Chống brute-force đăng nhập bằng Rate Limit** — `RateLimitAndSecurityHeadersApiTests.authLoginReturns429ProblemJsonWhenRateLimitExceeded`:
   - 5 lần `POST /auth/login` sai liên tiếp từ IP `203.0.113.10` nhận `401` với `X-RateLimit-Remaining` giảm từ `4 → 0`; lần thứ 6 nhận **`429 Too Many Requests`** (`code = "RATE_LIMIT_EXCEEDED"`, `type = "urn:keosan:problem:rate-limit-exceeded"`, có `Retry-After >= 1`).

### A.3. Bảng tổng hợp rủi ro còn tồn đọng & khuyến nghị khắc phục

| STT | Rủi ro còn tồn đọng (từ mã nguồn hiện tại) | Mức độ | Vị trí trong code | Khuyến nghị khắc phục |
|---:|---|---|---|---|
| 1 | **Rate Limiter lưu trong bộ nhớ (`ConcurrentHashMap`)**: Không chia sẻ trạng thái khi scale ngang nhiều instance và chưa có cơ chế dọn (eviction/TTL) các bucket cũ, tiềm ẩn tăng RAM khi bị quét từ nhiều IP. | **Cao** (khi scale) | `RateLimitFilter.java` (`buckets = new ConcurrentHashMap<>()`) | Chuyển Token Bucket sang **Redis** (Bucket4j + Redis hoặc Lua script) với TTL theo key; nếu giữ in-memory cho 1 node, thay `ConcurrentHashMap` bằng Caffeine cache có `expireAfterAccess` và `maximumSize`. |
| 2 | **Tin tưởng header `X-Forwarded-For` trực tiếp**: `extractClientIp` lấy IP đầu tiên trong `X-Forwarded-For`; nếu backend bị truy cập trực tiếp không qua reverse proxy tin cậy, kẻ tấn công có thể giả mạo IP để vượt giới hạn rate limit. | **Trung bình** | `RateLimitFilter.java` (`extractClientIp`) | Cấu hình Spring `server.forward-headers-strategy=framework` kết hợp danh sách `trusted-proxies` (Render/Cloudflare), hoặc lấy IP từ proxy tin cậy thay vì đọc thô `X-Forwarded-For`. |
| 3 | **`spring.jpa.hibernate.ddl-auto=update` & `show-sql=true` mặc định**: Tự động sửa schema bằng Hibernate trên production có thể gây lệch schema hoặc khóa bảng ngoài ý muốn; `show-sql=true` làm tăng nhiễu log và tốn I/O. | **Trung bình – Cao** | `Backend/src/main/resources/application.properties` (dòng 7–8) | Áp dụng **Flyway** quản lý toàn bộ `Backend/migrations/V001..V006` và đổi production profile sang `ddl-auto=validate`, `show-sql=false`. |
| 4 | **Quản lý Secret, Rotation & `X-Internal-Api-Key` cho `CvService`**: `app.ai.cv.api-key` mặc định rỗng trong `application.properties`; nếu quên đặt trên môi trường triển khai, header `X-Internal-Api-Key` sẽ không được gửi. Chưa có quy trình xoay vòng định kỳ `DB_PASSWORD`, `CLOUDINARY_URL`, `DOCKERHUB_TOKEN`, `APP_AI_GEMINI_API_KEYS`. | **Trung bình** | `application.properties` (dòng 18, 24), `CvDamageClient.java` (dòng 67–70) | Bắt buộc cấu hình `APP_AI_CV_API_KEY` (khớp `CV_INTERNAL_API_KEY` của `CvService`) trên Render, bật fail-fast khi profile production thiếu secret, và lập lịch xoay vòng secret theo quý. |
| 5 | **Giới hạn Upload & Kiểm tra nội dung file**: Multipart giới hạn `max-file-size=5MB`, `max-request-size=6MB`; ảnh thuê dụng cụ đã kiểm tra MIME/header và upload lên Cloudinary dạng `authenticated`, nhưng chưa có bước quét malware/re-encode tập trung hoặc hạn mức số file theo user/ngày. | **Thấp – Trung bình** | `application.properties` (dòng 12–13), `CloudinaryRentalPhotoService` | Giữ giới hạn 5MB/6MB, bổ sung quota upload theo ngày/booking và kiểm tra magic bytes + re-encode ảnh khi mở rộng quy mô. |

---

## Phần B — Kế hoạch Quản lý Vòng đời API & Vận hành (API Lifecycle & Operations)

### B.1. Chiến lược Versioning & Phân loại thay đổi

Hệ thống áp dụng chiến lược **kết hợp 2 tầng**:
1. **URI Path Versioning (`/api/v1`)** qua `server.servlet.context-path=/api/v1`: dùng cho thay đổi **Major** toàn hệ thống (đổi mô hình xác thực, tái cấu trúc lớn toàn bộ resource).
2. **Header Versioning (`X-API-Version`)**: dùng cho tiến hóa **từng endpoint riêng lẻ** (như `GET /api/v1/courts/{courtId}/quote`) mà không cần nhân bản toàn bộ đường dẫn `/api/v2/...` cho các endpoint không đổi.

| Loại thay đổi | Ví dụ cụ thể | Chính sách xử lý |
|---|---|---|
| **Backward-Compatible (Non-breaking)** | Thêm trường optional mới trong response (vd: `kycComplete`, `weekendPricePerHour`), thêm query param/filter tùy chọn, thêm endpoint mới, thêm giá trị enum mới được tài liệu hóa. | Phát hành trực tiếp trên version hiện tại (`/api/v1`), cập nhật `openapi.yaml`, kiểm bằng `npm run contract:check`. |
| **Breaking Change** | Đổi kiểu dữ liệu trường (vd: `totalPrice: number` → `total: {amount, currency}`), đổi tên/xóa trường, thắt chặt validation bắt buộc trên payload cũ, đổi ngữ nghĩa HTTP status code. | **Bắt buộc** phát hành version mới qua `X-API-Version` (hoặc `/api/v2` nếu diện rộng), duy trì chạy song song bản cũ kèm cơ chế Deprecation/Sunset. |

### B.2. Kịch bản thực tế `v1 → v2` trên `GET /api/v1/courts/{courtId}/quote`

Cài đặt thực tế tại `CourtController.getQuote(...)` và được kiểm thử tự động bởi `QuoteVersioningApiTests` (`3/3 PASS`):

#### So sánh hợp đồng v1 (`CourtService.Quote`) và v2 (`CourtController.QuoteV2`)

| Thuộc tính | v1 (Mặc định hoặc `X-API-Version: 1`) | v2 (`X-API-Version: 2`) |
|---|---|---|
| **Header phản hồi version** | `X-API-Version-Served: 1` | `X-API-Version-Served: 2` |
| **Header thông báo Deprecation** | `Deprecation: true`<br>`Sunset: Wed, 30 Jun 2027 23:59:59 GMT`<br>`Link: </api/v1/courts/{courtId}/quote>; rel="successor-version"` | *(Không có)* |
| **Biểu diễn tiền tệ** | Phẳng: `currency: "VND"`, `totalPrice: 300000`, `lines[].amount: 150000` | Đối tượng `Money`: `baseRate: {amount, currency}`, `total: {amount, currency}`, `lines[].price: {amount, currency}` |
| **Metadata ngữ cảnh** | Không có `apiVersion`, `timezone`, `baseRate` | Bổ sung `apiVersion: "2"`, `timezone: "Asia/Ho_Chi_Minh"`, `baseRate` |
| **Version không hỗ trợ** | — | Nếu gửi `X-API-Version` ngoài `1, 2` (vd: `99`) → trả **`400 Bad Request`** (`code = "UNSUPPORTED_API_VERSION"`, RFC 9457) |

#### Lộ trình Migration 3 giai đoạn
1. **Giai đoạn 1 — Dual-Support (Hiện tại):** Cả `v1` và `v2` chạy song song trên cùng endpoint `/api/v1/courts/{courtId}/quote`. Client cũ không gửi header vẫn hoạt động bình thường (`v1`), client mới gửi `X-API-Version: 2`.
2. **Giai đoạn 2 — Deprecation Notice (Đang kích hoạt cho v1):** Mọi phản hồi `v1` tự động đính kèm chuẩn RFC 8594/9745 (`Deprecation: true`, `Sunset: Wed, 30 Jun 2027 23:59:59 GMT`, `Link: ...; rel="successor-version"`) để client và hệ thống giám sát phát hiện sớm trước thời điểm ngừng hỗ trợ.
3. **Giai đoạn 3 — Sunset (Sau `30/06/2027`):** Khi tỷ lệ traffic dùng `v1` giảm về `< 1%`, chuyển mặc định sang `v2` và trả `410 Gone` (hoặc `400 UNSUPPORTED_API_VERSION`) cho yêu cầu `X-API-Version: 1`.

### B.3. Quy trình Release (CI/CD), Vận hành & Monitoring

#### 1. Pipeline CI/CD tự động (`.github/workflows/backend-ci-cd.yml`)
- **Trigger:** `push` / `pull_request` vào `main` có thay đổi trong `Backend/**` hoặc workflow, hoặc chạy tay qua `workflow_dispatch`.
- **Job 1 — `test` (`ubuntu-latest`, JDK 21 Temurin):** Chạy `mvn -B test -Dtest='!BookingMysqlTests,!BackendApplicationTests'` (hiện `80/80 PASS`). PR không pass job `test` sẽ bị chặn merge.
- **Job 2 — `deploy` (chỉ chạy trên `main` sau khi `test` pass):**
  1. Kiểm tra đủ 3 secrets bắt buộc: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `RENDER_DEPLOY_HOOK`.
  2. Build & push Docker image từ `Backend/Dockerfile` lên Docker Hub với 2 tag: `:latest` và `:${{ github.sha }}` (tag bất biến theo commit SHA để phục vụ rollback nhanh).
  3. Gọi `curl -fsS -X POST "$RENDER_DEPLOY_HOOK"` để Render tự động kéo image mới và triển khai.
- **Frontend:** Triển khai qua **Cloudflare Pages** (tự động build từ `Frontend/`, kèm Pages Functions proxy `/api/v1/*` kiểm tra cross-site auth).

#### 2. Vận hành, Giám sát & Cơ chế Fallback
- **Health Probe:** `GET /api/v1/health` (miễn rate limit, trả `{"status":"UP","aiProvider":"stub|live"}`) dùng làm liveness/readiness check cho Render.
- **Structured Request Monitoring:** `RequestLoggingFilter` ghi `method`, `path`, `status`, `durationMs` cho mọi request (phân mức `INFO`/`WARN`/`ERROR`), cho phép lọc nhanh lỗi `5xx` và truy vấn chậm.
- **Khả năng chịu lỗi của tầng AI (`HybridAiProviderClient` & `AiProviderClient`):**
  - Khi đánh giá hư hại dụng cụ ở chế độ `hybrid`, hệ thống gọi `CvDamageClient` (`CvService`, timeout mặc định `5s`, ngưỡng `confidenceThreshold = 0.75`).
  - Nếu `CvService` trả độ tin cậy `< 0.75` (`reason=low_confidence`) hoặc gặp lỗi/timeout (`reason=cv_unavailable`), `HybridAiProviderClient` ghi log `WARN` và **tự động fallback** sang `fallbackClient` (Gemini với cơ chế xoay vòng tối đa 6 API key hoặc Stub) thay vì trả lỗi `500` cho người dùng.

#### 3. Quy trình xử lý sự cố & Rollback
1. **Phát hiện (Detect):** Giám sát `GET /api/v1/health`, tỷ lệ log `ERROR` (`status >= 500`) từ `RequestLoggingFilter`, và cảnh báo `WARN` fallback từ `HybridAiProviderClient`.
2. **Khoanh vùng (Mitigate):**
   - Nếu lỗi phát sinh từ dịch vụ AI/CV bên ngoài: chuyển biến môi trường `APP_AI_PROVIDER=stub` (hoặc `APP_AI_CV_FALLBACK_PROVIDER=stub`) trên Render để giữ toàn bộ luồng đặt sân/thanh toán hoạt động ổn định.
   - Nếu bị spam/tấn công tầng ứng dụng: đảm bảo `APP_RATE_LIMIT_ENABLED=true` và hạ tạm ngưỡng `APP_RATE_LIMIT_AUTH_PER_MINUTE` / `DEFAULT_PER_MINUTE`.
3. **Rollback ứng dụng:**
   - Do CI/CD luôn gắn tag bất biến `${DOCKERHUB_USERNAME}/datsan-be:<commit-sha>`, có thể rollback ngay bằng cách chọn **Rollback to previous deploy** trên Render Dashboard hoặc trỏ image tag về `<previous-good-sha>` (hoặc `git revert` trên `main` để pipeline tự build & deploy lại bản sạch).
   - Với thay đổi DB: các migration `V005` (index), `V006` (bổ sung cột nullable) đều theo nguyên tắc **expand-only / backward-compatible**, giúp code bản trước vẫn chạy an toàn nếu cần rollback ứng dụng mà không phải drop dữ liệu.
