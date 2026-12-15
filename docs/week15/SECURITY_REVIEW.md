# Báo cáo Đánh giá An toàn Bảo mật API (Security Review) — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Tham chiếu chuẩn:** OWASP API Security Top 10 (2023), RFC 9457 (Problem Details for HTTP APIs).  
**Bằng chứng kiểm chứng tự động:** `SecurityAuditApiTests` (4/4 pass), `RateLimitAndSecurityHeadersApiTests` (3/3 pass), `AuthApiTests` (5/5 pass), `OwnerUpgradeApiTests` (9/9 pass — gồm KYC & PII masking), `ErrorResponseApiTests` (9/9 pass), `HybridAiProviderClientTests` (6/6 pass).

---

## 1. Kiến trúc Xác thực & Quản lý phiên (Authentication — AuthN)

Hệ thống áp dụng mô hình **Stateless API** (`SessionCreationPolicy.STATELESS` trong `SecurityConfig`), tách bạch rõ vòng đời giữa Access Token và Refresh Token:

| Thành phần | Cơ chế triển khai thực tế trong mã nguồn | Mục tiêu bảo mật |
|---|---|---|
| **Mật khẩu người dùng** | Hash bằng `BCryptPasswordEncoder` (`AuthBeans.passwordEncoder()`), không bao giờ trả trường `passwordHash` trong response (`AuthUser`, `AuthApiTests`). | Chống lộ mật khẩu dạng rõ nếu DB bị rò rỉ; chống brute-force nhờ adaptive cost factor của BCrypt. |
| **Access Token** | Bearer token ngẫu nhiên sống **15 phút** (900 giây), lưu hash SHA-256 (64 ký tự hex) trong bảng `auth_sessions` (`AuthService`), gửi qua header `Authorization: Bearer <token>`. Phía Frontend chỉ lưu trong **RAM (in-memory state)**, tuyệt đối **không lưu `localStorage`/`sessionStorage`**. | Giảm thiểu rủi ro đánh cắp phiên qua XSS (tránh persistence token trong Web Storage) và giới hạn cửa sổ phơi nhiễm nếu token bị lộ. |
| **Refresh Token** | Sống **7 ngày**, lưu dạng cookie `keosan_refresh` với cờ `HttpOnly`, `Secure` (tắt được khi dev HTTP qua `APP_AUTH_SECURE_COOKIE=false`), `SameSite=Strict`. Thực hiện **Refresh Token Rotation** mỗi lần gọi `POST /auth/refresh` và thu hồi toàn bộ phiên khi gọi `POST /auth/logout`. | JavaScript phía trình duyệt không đọc được cookie (`HttpOnly`); `SameSite=Strict` + kiểm tra `Origin` header chống CSRF; rotation phát hiện và vô hiệu hóa token cũ nếu bị đánh cắp. |
| **Đăng ký tài khoản** | `POST /auth/register` luôn ép vai trò `Role.CUSTOMER`, bỏ qua mọi giá trị `role` gửi từ client (`AuthApiTests.registrationHashesPasswordAndAssignsCustomerRole`). | Chống leo thang đặc quyền (Mass Assignment / Privilege Escalation) ngay từ bước tạo tài khoản. |

---

## 2. Phân quyền đa tầng (Authorization — AuthZ) & Phòng chống BOLA / BFLA

Hệ thống áp dụng cơ chế **Defense-in-Depth** gồm 2 lớp phân quyền độc lập:

### Lớp 1: RBAC theo vai trò tại `SecurityConfig` (chống BFLA — OWASP API5)
- 3 vai trò rõ ràng: `CUSTOMER`, `OWNER`, `ADMIN`.
- Chính sách mặc định đóng (**deny-by-default**): `.anyRequest().denyAll()` ở cuối `SecurityFilterChain`.
- Chỉ công khai các endpoint đọc danh mục/tra cứu công khai (`/health`, `/swagger-ui.html`, `/openapi.yaml`, `GET /venues`, `GET /courts/*/availability`, `GET /courts/*/quote`, `POST /ai/voice-search`, `POST /auth/*`).
- Các thao tác quản trị và vận hành khóa chặt theo role:
  - `ADMIN`: `POST/PUT/DELETE /sport-types`, `GET /owner-requests`, `POST /owner-requests/*/approve|reject`.
  - `OWNER`: `POST/PUT/DELETE /venues`, `/courts`, `/venues/*/services`, `PATCH/POST /bookings/*/confirm|complete`, `GET/POST /equipment-rentals/*/damage-assessment`.
  - `CUSTOMER`: `POST /bookings`, `POST /bookings/*/payments`, `POST/PUT/DELETE /reviews`, `POST /owner-requests`.

### Lớp 2: Kiểm tra quyền sở hữu đối tượng tại `AccessRules` (chống BOLA — OWASP API1)
- Mọi thao tác trên tài nguyên cụ thể (`Booking`, `Venue`, `Court`, `Review`, `EquipmentRental`, `RentalPhoto`) đều đi qua `AccessRules` (`requireBookingAccess`, `requireBookingOwner`, `requireOwner`, `requireVisible`).
- **Chống lộ thông tin tồn tại tài nguyên (Object Enumeration):** Khi người dùng hợp lệ cố truy cập hoặc hủy tài nguyên của người khác (vd: Customer A gọi `GET /bookings/{id}` hoặc `POST /bookings/{id}/cancel` của Customer B), hệ thống trả **`404 Not Found`** với `code = "RESOURCE_NOT_FOUND"` thay vì `403`, ngăn kẻ tấn công dò ID hợp lệ.

### Bằng chứng kiểm toán tự động (`SecurityAuditApiTests`)
| Kịch bản OWASP | Test method trong `SecurityAuditApiTests` | Kết quả xác minh |
|---|---|---|
| **API1 — BOLA** | `bolaPreventsCustomerAFromViewingOrCancellingCustomerBBooking` | Customer A gọi `GET /bookings/55` và `POST /bookings/55/cancel` của Customer B → đều trả `404` (`RESOURCE_NOT_FOUND`), `cancelBooking()` không bao giờ được gọi. |
| **API5 — BFLA** | `bflaBlocksCustomerFromAdminAndOwnerOnlyEndpoints` | Customer gọi `POST /sport-types` (chỉ ADMIN) và `POST /venues` (chỉ OWNER) → đều trả `403` (`ACCESS_DENIED`). |
| **API2 — Broken Auth** | `brokenAuthRejectsMissingAndInvalidBearerTokens` | Thiếu token trên `/users/me`, `POST /bookings` → `401 AUTHENTICATION_REQUIRED`; Bearer token sai → `401 INVALID_ACCESS_TOKEN`. |
| **API3 / Injection** | `inputValidationReturnsRfc9457WithoutLeakingStackTrace` | `PUT /reviews/1` với `rating=9`, comment rỗng và `POST /bookings` với `{}` → trả `400` chuẩn `application/problem+json`, không chứa `java.lang`, `Exception`, `stackTrace`. |

---

## 3. Input Validation, Bảo vệ Dữ liệu Nhạy cảm & Hạ tầng

1. **Input Validation & Chuẩn lỗi RFC 9457:**
   - Kết hợp Jakarta Bean Validation (`@Valid`, `@NotNull`, `@Min`, `@Max`, `@NotBlank`, `@Size`) và lớp kiểm tra nghiệp vụ tập trung `Validators` (`validateVenue`, `validateCourt`, `validateBooking`, `validatePagination`).
   - Toàn bộ truy vấn DB sử dụng JPQL/Spring Data JPA có tham số hóa (parameterized queries), tránh SQL Injection.
   - Mọi lỗi 4xx/5xx (từ cả `SecurityConfig` và `GlobalExceptionHandler`) trả thống nhất `Content-Type: application/problem+json` theo cấu trúc `ApiErrorResponse`. Lớp `ApiErrorResponse.FieldError.sanitize()` tự động ẩn `rejectedValue` đối với các trường chứa từ khóa nhạy cảm (`password`, `secret`, `token`, `authorization`, `cookie`, `credential`, `idcard`, `bankaccount`).
2. **Bảo vệ PII cho hồ sơ KYC Chủ sân (OWASP API3 — BOPLA):**
   - `OwnerUpgradeRequest` (bổ sung qua migration `V006__owner_kyc_and_venue_metadata.sql`) lưu thông tin xác minh chủ sân gồm `id_card_number` (CCCD), `business_license_number`, `sports_license_number`, `bank_name`, `bank_account_number`, `bank_account_holder`, kèm kiểm tra chặt định dạng đầu vào (`^\d{12}$` cho số CCCD, `^\d{6,20}$` cho số tài khoản ngân hàng).
   - **Masking theo vai trò tại `OwnerUpgradeResponse`:**
     - `OwnerUpgradeResponse.forApplicant()` (trả cho `CUSTOMER` tại `POST /owner-requests` và `GET /owner-requests/me`): chỉ trả `idCardNumberMasked` và `bankAccountNumberMasked` (kèm cờ `kycComplete`), **tuyệt đối không trả plaintext** `idCardNumber` hay `bankAccountNumber`.
     - `OwnerUpgradeResponse.forAdmin()` (trả cho `ADMIN` khi xét duyệt tại `GET /owner-requests`, `POST /owner-requests/{id}/approve|reject`): chỉ trả đầy đủ giá trị phục vụ đối chiếu thẩm định hồ sơ.
   - **Chống rò rỉ PII qua lỗi validation & log:** `ApiErrorResponse` bổ sung `idcard` và `bankaccount` vào `SENSITIVE_FIELD_KEYWORDS` nên khi trả `400 Bad Request` do sai định dạng CCCD/STK, `rejectedValue` bị ẩn hoàn toàn (không echo PII ngược ra response); `RequestLoggingFilter` chỉ ghi `method`, `path`, `status`, `durationMs` và tuyệt đối không ghi body request. Đã kiểm chứng tự động tại `OwnerUpgradeApiTests` (9/9 pass).
3. **Bảo mật giao tiếp nội bộ với `CvService` (`APP_AI_PROVIDER=hybrid`):**
   - Giao tiếp service-to-service từ `CvDamageClient` tới `POST /internal/v1/damage-assess` của `CvService` hỗ trợ xác thực qua header `X-Internal-Api-Key` (cấu hình đồng bộ qua `APP_AI_CV_API_KEY` ở Backend và `CV_INTERNAL_API_KEY` ở `CvService`; `CvService` so sánh constant-time bằng `hmac.compare_digest` và trả `401 Unauthorized` nếu sai/thiếu key).
   - `CvDamageClient` cấu hình timeout ngắn (`app.ai.cv.timeout-seconds=5`, ép `HTTP/1.1`) để chống treo thread pool khi service CV gặp sự cố hoặc quá tải; mọi lỗi mạng/timeout được `HybridAiProviderClient` bắt gọn và tự động fallback sang Gemini/Stub mà không trả `500` hay lộ stack trace.
4. **Lưu trữ ảnh & Xác thực tài sản (Cloudinary):**
   - Ảnh thuê dụng cụ (trước/sau check-out) được upload qua `CloudinaryRentalPhotos` ở chế độ **`authenticated`** (không công khai URL tĩnh), lưu kèm **SHA-256 checksum** để chống giả mạo ảnh, giới hạn kích thước upload (`5MB/file`, `6MB/request`), và chỉ cấp **signed URL tạm thời** qua endpoint có phân quyền `GET /rentals/{id}/photos/{photoId}/link`.
5. **Quản lý Secrets:**
   - Toàn bộ thông tin kết nối DB (`DB_HOST`, `DB_USER`, `DB_PASSWORD`), Cloudinary credentials, `APP_AI_CV_API_KEY` và danh sách Gemini API keys (`APP_AI_GEMINI_API_KEYS`) được nạp từ biến môi trường; file `.env` bị loại khỏi Git trong `.gitignore`. `ApiKeyRotator` chỉ log vị trí `slot X/6`, tuyệt đối không ghi raw API key ra log hay lỗi `503`.
6. **Security Headers (triển khai tại `SecurityConfig`):**
   - `X-Content-Type-Options: nosniff` — ngăn trình duyệt đoán MIME type (MIME sniffing).
   - `X-Frame-Options: DENY` — chống Clickjacking nhúng vào `<iframe>`.
   - `Referrer-Policy: no-referrer` — không rò rỉ URL/query string sang domain ngoài.
   - `Cache-Control: no-store` — gắn bắt buộc cho các endpoint chứa dữ liệu phiên/cá nhân (`/auth/**` và `/users/me`), ngăn proxy hoặc trình duyệt lưu cache thông tin nhạy cảm; vẫn giữ `/swagger-ui.html` và `/openapi.yaml` truy cập bình thường.

---

## 4. Rate Limiting & Structured Logging

### 4.1. In-Memory Token Bucket Rate Limiting (`RateLimitFilter` & `RateLimitProperties`)
Đăng ký trong `SecurityConfig` chạy **sau `BearerFilter`** (đọc được `AuthPrincipal` từ `SecurityContextHolder`), cấu hình qua `app.rate-limit.*`:

| Tier | Phạm vi áp dụng | Ngưỡng mặc định | Khóa định danh bucket |
|---|---|---|---|
| **Auth** | `POST /auth/login`, `POST /auth/register` | **5 req / phút** | `auth:ip:<clientIp>` (ưu tiên phần tử đầu `X-Forwarded-For`, fallback `remoteAddr`) |
| **AI** | `/ai/**`, `/equipment-rentals/*/damage-assessment` | **10 req / phút** | `ai:user:<userId>` (nếu đã đăng nhập) hoặc `ai:ip:<clientIp>` |
| **Default** | Toàn bộ endpoint nghiệp vụ còn lại | **120 req / phút** | `default:user:<userId>` hoặc `default:ip:<clientIp>` |
| **Miễn trừ** | `/health`, `/swagger-ui/**`, `/swagger-ui.html`, `/openapi.yaml`, `/v3/api-docs/**`, `OPTIONS` | Không giới hạn | — |

- Mọi response thuộc phạm vi áp dụng đều gắn `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset` (epoch seconds).
- Khi vượt ngưỡng: trả `HTTP 429 Too Many Requests`, `Content-Type: application/problem+json`, `code = "RATE_LIMIT_EXCEEDED"`, kèm header `Retry-After` ($\ge 1$ giây). Đã kiểm chứng tự động tại `RateLimitAndSecurityHeadersApiTests`.

### 4.2. Structured Request Logging (`RequestLoggingFilter`)
- Ghi nhận đầy đủ `method`, `path`, `status`, `durationMs` (mức `INFO` cho 2xx/3xx, `WARN` cho 4xx, `ERROR` cho 5xx).
- Không ghi body request, không ghi header `Authorization`, `Cookie`, mật khẩu hay token ra log.

---

## 5. Rủi ro còn tồn đọng & Khuyến nghị khắc phục

| Mức độ | Rủi ro hiện tại | Ảnh hưởng | Khuyến nghị khắc phục |
|---|---|---|---|
| **Cao** | **In-memory Rate Limiter (`ConcurrentHashMap`)** | Khi scale ngang nhiều instance Backend sau Load Balancer, mỗi instance giữ bộ đếm riêng → ngưỡng thực tế bị nhân theo số replica và bị reset khi restart. | Chuyển backend lưu trữ bucket sang **Redis** (dùng Bucket4j + Redis hoặc Lua script atomic) trước khi chạy multi-replica. |
| **Cao** | **Chưa tích hợp Webhook IPN có chữ ký HMAC cho cổng thanh toán thật** | Hiện tại `PaymentService` tạo bản ghi DB và xác nhận thủ công/demo (`POST /payments/{id}/confirm`); chưa có xác thực chữ ký callback từ VNPay/MoMo. | Bổ sung endpoint callback `POST /payments/vnpay/ipn` xác minh chữ ký **HMAC-SHA512**, kiểm tra idempotency theo `transactionRef` và số tiền khớp đơn hàng. |
| **Trung bình** | **Lưu trữ plaintext CCCD & STK KYC tại tầng DB (`id_card_number`, `bank_account_number`)** | Dù đã masking ở tầng API (`OwnerUpgradeResponse`) và ẩn trong lỗi validation/log, dữ liệu PII trong bảng `owner_upgrade_requests` hiện chưa được mã hóa ở mức cột tại DB. | Áp dụng **column-level encryption** (JPA `AttributeConverter` với AES-256-GCM + quản lý khóa qua KMS/Vault) cho `id_card_number` và `bank_account_number` trước khi đưa vào vận hành production thật. |
| **Trung bình** | **`spring.jpa.hibernate.ddl-auto=update` trong `application.properties`** | Tự động thay đổi schema khi khởi động có thể gây lệch schema hoặc lock bảng ngoài ý muốn trên môi trường production. | Chuyển sang `spring.jpa.hibernate.ddl-auto=validate` trên production và quản lý toàn bộ script `Backend/migrations/V001..V006` tự động bằng **Flyway** hoặc **Liquibase**. |
| **Thấp** | **Độ tin cậy của header `X-Forwarded-For`** | Nếu ứng dụng nhận traffic trực tiếp không qua reverse proxy tin cậy, client có thể giả mạo `X-Forwarded-For` để né rate limit theo IP. | Cấu hình `server.forward-headers-strategy=framework` và chỉ tin cậy dải IP của reverse proxy (Render / Cloudflare) ở tầng mạng. |
