# API Quickstart & Developer Guide (`API_QUICKSTART`) — Đặt Sân (Kèo Sân)

**Dự án:** Đặt Sân (`HK1_2627_INT3505E_2_Group4`)  
**API Base Path:** `/api/v1` (mặc định local: `http://127.0.0.1:8080/api/v1`)  
**Đặc tả OpenAPI 3.1.0:** [`Backend/src/main/resources/static/openapi.yaml`](../Backend/src/main/resources/static/openapi.yaml)  
**Swagger UI tương tác:** `/api/v1/swagger-ui.html` (OpenAPI YAML sống tại `/api/v1/openapi.yaml`)

---

## 1. API as a Product — Giá trị, Use Cases & Chỉ số thành công

### 1.1. Giá trị mang lại cho API Consumers
Đặt Sân API được thiết kế theo hướng **API-first / API as a Product**, cho phép Web App (React/Vite), ứng dụng di động và đối tác tích hợp thứ ba xây dựng trải nghiệm đặt sân thể thao mà không phụ thuộc vào tầng giao diện:
- **Chuẩn hóa hợp đồng & dễ tích hợp:** Đặc tả OpenAPI 3.1.0 đồng bộ trực tiếp với mã nguồn (`42` operations được kiểm tự động qua `npm run contract:check`), mọi lỗi 4xx/5xx đều tuân theo chuẩn **RFC 9457 Problem Details (`application/problem+json`)**.
- **An toàn giao dịch & chống đặt trùng:** Hỗ trợ `Idempotency-Key` trên `POST /api/v1/bookings` và `POST /api/v1/bookings/{bookingId}/payments`, khóa bi quan (`PESSIMISTIC_WRITE`) tránh double-booking và cơ chế giữ chỗ tự hủy (`expiresAt`).
- **Tích hợp AI & CV sẵn sàng dùng ngay:** Tìm sân bằng giọng nói (`POST /api/v1/ai/voice-search`), tóm tắt đánh giá cơ sở (`GET /api/v1/venues/{venueId}/reviews/summary`), và đánh giá hư hại dụng cụ thuê qua mô hình Hybrid CV/LLM (`POST /api/v1/equipment-rentals/{rentalId}/damage-assessment`).

### 1.2. 3 nhóm Use Cases chính

| Nhóm đối tượng | Vai trò (`Role`) | Luồng nghiệp vụ cốt lõi qua API |
|---|---|---|
| **1. Người chơi (Customer)** | `CUSTOMER` | Tìm kiếm cơ sở (`GET /venues`), xem lịch trống (`GET /courts/{id}/availability`) & báo giá (`GET /courts/{id}/quote`), đặt sân kèm `Idempotency-Key` (`POST /bookings`), thuê thêm dụng cụ (`POST /bookings/{id}/services`), chụp ảnh nhận/trả dụng cụ (`POST /rentals/{id}/photos`), khởi tạo thanh toán (`POST /bookings/{id}/payments`), viết đánh giá (`POST /venues/{id}/reviews`), gửi yêu cầu nâng cấp Owner kèm KYC (`POST /owner-requests`). |
| **2. Chủ sân (Owner)** | `OWNER` | Quản lý cụm sân & danh mục sân (`POST/PUT/DELETE /venues`, `/courts`), xác nhận/hoàn thành/hủy booking (`PATCH/POST /bookings/{id}/confirm|complete|cancel`), xác nhận thanh toán (`PATCH/POST /payments/{id}/confirm`), quản lý kho dịch vụ & tài sản cho thuê (`/venues/{id}/services`, `/assets`), check-in/giao dụng cụ/check-out, kích hoạt AI/CV đánh giá hư hại dụng cụ (`POST /equipment-rentals/{id}/damage-assessment`). |
| **3. Quản trị viên (Admin)** | `ADMIN` | Quản trị danh mục môn thể thao (`POST/PUT/DELETE /sport-types`), xem danh sách yêu cầu nâng cấp Owner kèm thông tin KYC đầy đủ (`GET /owner-requests`), phê duyệt hoặc từ chối hồ sơ (`POST /owner-requests/{id}/approve|reject`), giám sát đánh giá hư hại thiết bị. |

### 1.3. Chỉ số đánh giá thành công (SLI / SLO & KPIs)

| Nhóm chỉ số | Chỉ số đo (SLI / KPI) | Mục tiêu (SLO / Target) | Nguồn đo hiện có trong hệ thống |
|---|---|---|---|
| **Availability** | Tỷ lệ thành công trên `GET /api/v1/health` và các endpoint đọc catalog | `>= 99.5%` (môi trường cloud) | `HealthController`, `RequestLoggingFilter` |
| **Latency (Catalog Read)** | Độ trễ `p95` / `p99` trên `GET /venues`, `availability`, `quote` | `p95 < 150 ms`, `p99 < 300 ms` (local thực đo: `p95 = 12 ms`, `p99 = 18 ms` ở 50 VU) | Locust (`docs/PERFORMANCE_EVIDENCE.md`) & `durationMs` trong `RequestLoggingFilter` |
| **Reliability** | Tỷ lệ lỗi `5xx` dưới tải chuẩn | `< 0.1%` (thực đo local: `0.00%`) | `RequestLoggingFilter` (log `ERROR` khi `status >= 500`) |
| **Developer Experience (DX)** | Thời gian từ lúc đọc tài liệu đến khi gọi thành công luồng Login → Quote → Booking (TTFC) | `< 10 phút` | `docs/API_QUICKSTART.md` + `/api/v1/swagger-ui.html` |
| **Contract & Quality** | Tỷ lệ pass CI offline test + OpenAPI contract check | `100%` trước khi merge vào `main` | `.github/workflows/backend-ci-cd.yml`, `npm run contract:check` |

---

## 2. Cơ chế Xác thực (Authentication)

Hệ thống sử dụng cơ chế **stateless Bearer opaque access token** (43 ký tự Base64URL sinh từ `SecureRandom`, lưu dạng SHA-256 hash trong bảng phiên `AuthSession`) kết hợp **HttpOnly refresh cookie xoay vòng (rotation)** được định nghĩa trong `AuthController` và `AuthService`:

| Thành phần | Tên / Header | Thời hạn (TTL) | Thuộc tính & Cơ chế bảo mật |
|---|---|---|---|
| **Access Token** | `Authorization: Bearer <accessToken>` | **15 phút** (`expiresIn: 900` giây) | Xác thực qua `SecurityConfig.BearerFilter`; không lưu cookie, client tự đính kèm trong header `Authorization`. |
| **Refresh Cookie** | `Cookie: keosan_refresh=<token>` | **7 ngày** (`604800` giây) | `HttpOnly`, `SameSite=Strict`, `Path=/`, `Secure=true` mặc định (khi chạy HTTP local đặt `APP_AUTH_SECURE_COOKIE=false`). Kiểm tra `Origin` & `Sec-Fetch-Site` chống CSRF (`ORIGIN_NOT_ALLOWED`). |
| **Refresh Flow** | `POST /api/v1/auth/refresh` | Xoay vòng mỗi lần gọi | Đọc cookie `keosan_refresh`, thu hồi cặp cũ và cấp cặp `accessToken` + `keosan_refresh` mới (token rotation), gắn `Cache-Control: no-store`. |
| **Logout** | `POST /api/v1/auth/logout` | — | Xóa phiên trong DB và trả `204 No Content` kèm `Set-Cookie: keosan_refresh=; Max-Age=0`. |

> **Lưu ý khi thử nghiệm local bằng `curl`:** Dùng cờ `-c cookies.txt` khi đăng nhập để lưu cookie `keosan_refresh`, và `-b cookies.txt` khi gọi `/api/v1/auth/refresh` hoặc `/api/v1/auth/logout`.

---

## 3. Quickstart Workflow Đầu-Cuối (5 bước với `curl`)

Giả sử Backend đang chạy tại `BASE_URL="http://127.0.0.1:8080/api/v1"`.

### Bước 1 — Đăng nhập (`POST /api/v1/auth/login`)

**Request:**
```bash
curl -i -c cookies.txt -X POST "http://127.0.0.1:8080/api/v1/auth/login" \
  -H "Content-Type: application/json" \
  -d '{
    "email": "customer@example.com",
    "password": "Password123!"
  }'
```

**Response (`200 OK`, kèm header `Set-Cookie: keosan_refresh=...; Path=/; Max-Age=604800; HttpOnly; SameSite=Strict` và `Cache-Control: no-store`):**
```json
{
  "data": {
    "accessToken": "k9X2mP7qR4sT8vW1yZ3bC5dF6gH0jL2nM4pQ6rS8tUv",
    "tokenType": "Bearer",
    "expiresIn": 900,
    "user": {
      "id": "101",
      "email": "customer@example.com",
      "fullName": "Nguyen Van A",
      "phone": "0901234567",
      "role": "CUSTOMER"
    }
  }
}
```

**Làm mới token khi gần hết hạn 15 phút (`POST /api/v1/auth/refresh`):**
```bash
curl -i -b cookies.txt -c cookies.txt -X POST "http://127.0.0.1:8080/api/v1/auth/refresh"
```
*(Trả về `200 OK` cùng cấu trúc `data` như `/auth/login` và xoay vòng cookie `keosan_refresh` mới).*

---

### Bước 2 — Tìm kiếm cơ sở (`GET /api/v1/venues`)

Endpoint công khai, hỗ trợ lọc theo `city`, `district`, `q`, `sportTypeId`, `teamSize`, `maxPrice`, `date`/`startTime`/`endTime`, phân trang Spring `Page` (đánh số trang từ `0`, sắp xếp theo `id` tăng dần).

**Request:**
```bash
curl -s "http://127.0.0.1:8080/api/v1/venues?city=Hanoi&page=0&size=12"
```

**Response (`200 OK`):**
```json
{
  "content": [
    {
      "id": 5,
      "name": "Cụm Sân Cầu Giấy Arena",
      "address": "18 Trần Thái Tông, Cầu Giấy",
      "district": "Cau Giay",
      "city": "Hanoi",
      "openTime": "06:00:00",
      "closeTime": "22:00:00",
      "status": "ACTIVE",
      "amenities": "parking,lights,water,changing"
    }
  ],
  "totalElements": 1,
  "totalPages": 1,
  "number": 0,
  "size": 12
}
```
*(Sau đó có thể gọi `GET /api/v1/venues/5/courts` để lấy `courtId`, ví dụ `courtId = 12`).*

---

### Bước 3 — Lấy báo giá sân (`GET /api/v1/courts/{courtId}/quote`)

Endpoint hỗ trợ **Header Versioning** qua `X-API-Version`:
- Mặc định (không gửi header hoặc `X-API-Version: 1`): trả payload **v1** kèm header cảnh báo `Deprecation: true`, `Sunset: Wed, 30 Jun 2027 23:59:59 GMT`, `Link: </api/v1/courts/{courtId}/quote>; rel="successor-version"`, `X-API-Version-Served: 1`.
- Gửi `X-API-Version: 2`: trả payload **v2** với đối tượng `Money` (`{amount, currency}`), `timezone`, `baseRate`, và `X-API-Version-Served: 2` (không có header `Deprecation`).

#### 3A. Gọi bản v1 (mặc định)
```bash
curl -i "http://127.0.0.1:8080/api/v1/courts/12/quote?start=2030-01-02T17:00:00%2B07:00&end=2030-01-02T18:00:00%2B07:00"
```

**Response (`200 OK`, `X-API-Version-Served: 1`, `Deprecation: true`, `Sunset: Wed, 30 Jun 2027 23:59:59 GMT`):**
```json
{
  "courtId": "12",
  "startTime": "2030-01-02T10:00:00Z",
  "endTime": "2030-01-02T11:00:00Z",
  "durationMinutes": 60,
  "currency": "VND",
  "totalPrice": 300000,
  "available": true,
  "lines": [
    {
      "startTime": "2030-01-02T10:00:00Z",
      "endTime": "2030-01-02T10:30:00Z",
      "amount": 150000
    },
    {
      "startTime": "2030-01-02T10:30:00Z",
      "endTime": "2030-01-02T11:00:00Z",
      "amount": 150000
    }
  ]
}
```

#### 3B. Gọi bản v2 (`X-API-Version: 2` — khuyến nghị)
```bash
curl -i -H "X-API-Version: 2" \
  "http://127.0.0.1:8080/api/v1/courts/12/quote?start=2030-01-02T17:00:00%2B07:00&end=2030-01-02T18:00:00%2B07:00"
```

**Response (`200 OK`, `X-API-Version-Served: 2`):**
```json
{
  "apiVersion": "2",
  "courtId": "12",
  "startTime": "2030-01-02T10:00:00Z",
  "endTime": "2030-01-02T11:00:00Z",
  "durationMinutes": 60,
  "timezone": "Asia/Ho_Chi_Minh",
  "available": true,
  "baseRate": {
    "amount": 200000,
    "currency": "VND"
  },
  "total": {
    "amount": 300000,
    "currency": "VND"
  },
  "lines": [
    {
      "startTime": "2030-01-02T10:00:00Z",
      "endTime": "2030-01-02T10:30:00Z",
      "price": {
        "amount": 150000,
        "currency": "VND"
      }
    },
    {
      "startTime": "2030-01-02T10:30:00Z",
      "endTime": "2030-01-02T11:00:00Z",
      "price": {
        "amount": 150000,
        "currency": "VND"
      }
    }
  ]
}
```

---

### Bước 4 — Tạo Booking kèm `Idempotency-Key` (`POST /api/v1/bookings`)

Yêu cầu vai trò `CUSTOMER`. Gửi kèm `Idempotency-Key` (1–64 ký tự khớp `[A-Za-z0-9._:-]`) để retry mạng an toàn mà không tạo booking trùng. Backend tự lấy `user` từ Bearer token và tự tính `totalPrice`.

**Request:**
```bash
curl -i -X POST "http://127.0.0.1:8080/api/v1/bookings" \
  -H "Authorization: Bearer <ACCESS_TOKEN>" \
  -H "Idempotency-Key: booking-20300102-court12-001" \
  -H "Content-Type: application/json" \
  -d '{
    "court": { "id": 12 },
    "startTime": "2030-01-02T17:00:00+07:00",
    "endTime": "2030-01-02T18:00:00+07:00",
    "note": "Đặt sân nhóm 4 người"
  }'
```

**Response (`201 Created`):**
```json
{
  "id": 55,
  "user": { "id": 101, "email": "customer@example.com", "fullName": "Nguyen Van A", "role": "CUSTOMER" },
  "court": { "id": 12, "name": "Sân Cầu Lông 1" },
  "startTime": "2030-01-02T17:00:00",
  "endTime": "2030-01-02T18:00:00",
  "totalPrice": 300000.00,
  "status": "PENDING",
  "expiresAt": "2030-01-02T16:15:00",
  "note": "Đặt sân nhóm 4 người"
}
```

> **Điều kiện chuyển trạng thái trước Bước 5:** Theo `BookingPaymentController.createPayment`, chỉ booking đang ở trạng thái `CONFIRMED` hoặc `COMPLETED` mới được khởi tạo thanh toán (nếu vẫn là `PENDING`, API trả `409 Conflict` với mã `INVALID_BOOKING_STATUS`). Chủ sân (`OWNER`) xác nhận booking qua:
> ```bash
> curl -X PATCH "http://127.0.0.1:8080/api/v1/bookings/55/confirm" \
>   -H "Authorization: Bearer <OWNER_ACCESS_TOKEN>"
> ```

---

### Bước 5 — Tạo thanh toán (`POST /api/v1/bookings/{id}/payments`)

Yêu cầu vai trò `CUSTOMER` (phải là chủ sở hữu booking). Phương thức hợp lệ (`PaymentMethod`): `CASH`, `BANK_TRANSFER`, `MOMO`, `VNPAY`. Hỗ trợ `Idempotency-Key`.

**Request:**
```bash
curl -i -X POST "http://127.0.0.1:8080/api/v1/bookings/55/payments" \
  -H "Authorization: Bearer <CUSTOMER_ACCESS_TOKEN>" \
  -H "Idempotency-Key: pay-booking-55-001" \
  -H "Content-Type: application/json" \
  -d '{
    "method": "VNPAY"
  }'
```

**Response (`201 Created`):**
```json
{
  "id": 88,
  "booking": { "id": 55, "status": "CONFIRMED" },
  "amount": 300000.00,
  "method": "VNPAY",
  "status": "PENDING",
  "transactionRef": "TXN-20300102-000088",
  "paidAt": null,
  "createdAt": "2030-01-02T16:05:12"
}
```

---

## 4. Chuẩn xử lý lỗi RFC 9457 (`application/problem+json`)

Mọi phản hồi lỗi 4xx/5xx (từ cả `SecurityConfig`, `RateLimitFilter` và `GlobalExceptionHandler`) đều dùng chung record `ApiErrorResponse` với `Content-Type: application/problem+json`, `type` có tiền tố `urn:keosan:problem:`, và **không bao giờ rò rỉ stack trace hay trường nhạy cảm** (`password`, `secret`, `token`, `authorization`, `cookie`, `credential`, `idcard`, `bankaccount` đều bị loại khỏi `rejectedValue`).

### 4.1. `400 Bad Request` (Validation / Unsupported API Version)
```json
{
  "type": "urn:keosan:problem:unsupported-api-version",
  "title": "Bad Request",
  "status": 400,
  "detail": "Unsupported X-API-Version '99'. Supported versions for GET /courts/{courtId}/quote are: 1, 2.",
  "instance": "/api/v1/courts/12/quote",
  "code": "UNSUPPORTED_API_VERSION",
  "timestamp": "2026-12-15T10:00:00Z",
  "errors": [
    {
      "field": "X-API-Version",
      "code": "UNSUPPORTED_VERSION",
      "message": "Supported versions are 1 and 2.",
      "rejectedValue": "99"
    }
  ]
}
```

### 4.2. `401 Unauthorized` (Thiếu hoặc sai Bearer token)
*(Đi kèm header `WWW-Authenticate: Bearer` hoặc `WWW-Authenticate: Bearer error="invalid_token"`)*
```json
{
  "type": "urn:keosan:problem:invalid-access-token",
  "title": "Unauthorized",
  "status": 401,
  "detail": "The provided Bearer access token is invalid, expired, or has been revoked. Refresh the session or log in again.",
  "instance": "/api/v1/users/me",
  "code": "INVALID_ACCESS_TOKEN",
  "timestamp": "2026-12-15T10:00:00Z"
}
```

### 4.3. `404 Not Found` (Resource Hiding — chống IDOR / BOLA)
Khi người dùng truy cập tài nguyên không tồn tại **hoặc không thuộc quyền sở hữu của mình** (ví dụ Customer A gọi `GET /api/v1/bookings/55` của Customer B), `AccessRules` thống nhất trả `404` thay vì `403` để không tiết lộ sự tồn tại của ID:
```json
{
  "type": "urn:keosan:problem:resource-not-found",
  "title": "Not Found",
  "status": 404,
  "detail": "Booking #55 was not found or is not accessible.",
  "instance": "/api/v1/bookings/55",
  "code": "RESOURCE_NOT_FOUND",
  "timestamp": "2026-12-15T10:00:00Z"
}
```

### 4.4. `429 Too Many Requests` (Rate Limit Exceeded)
*(Đi kèm các header `X-RateLimit-Limit`, `X-RateLimit-Remaining: 0`, `X-RateLimit-Reset`, `Retry-After`)*
```json
{
  "type": "urn:keosan:problem:rate-limit-exceeded",
  "title": "Too Many Requests",
  "status": 429,
  "detail": "Rate limit exceeded (5 requests per minute). Please retry after 12 second(s).",
  "instance": "/api/v1/auth/login",
  "code": "RATE_LIMIT_EXCEEDED",
  "timestamp": "2026-12-15T10:00:00Z"
}
```

---

## 5. Đề xuất hướng phát triển tiếp theo (API Roadmap)

1. **Webhook thanh toán & đối soát tự động:** Tích hợp cổng thanh toán thật (VNPay IPN / MoMo webhook) kèm xác thực chữ ký HMAC, idempotent callback xử lý chuyển trạng thái `PENDING → SUCCEEDED / REFUNDED` và hoàn tiền tự động khi hủy sân đúng chính sách (`cancellationPolicy`).
2. **Public Partner API & Multi-tenant:** Cấp API Key / OAuth2 Client Credentials theo từng đối tác (ví điện tử, nền tảng đặt lịch bên thứ ba) kết hợp rate limit theo tenant (lưu trên Redis) và phạm vi quyền (scopes).
3. **Nâng cấp Developer Portal & SDK:** Sinh tự động TypeScript/Java client SDK từ `openapi.yaml`, bổ sung Sandbox environment kèm dữ liệu demo reset định kỳ và Postman/Newman collection đồng bộ trong CI.
4. **Realtime & Event-driven Notifications:** Bổ sung WebSocket / Server-Sent Events hoặc outbound webhook cho chủ sân khi có booking mới, sắp hết hạn giữ chỗ (`expiresAt`) hoặc có kết quả đánh giá hư hại dụng cụ từ `CvService`.
