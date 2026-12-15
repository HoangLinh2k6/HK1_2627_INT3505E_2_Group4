# Đặt Sân (Kèo Sân) API — Quickstart & Developer Guide

**Phiên bản tài liệu:** v1.0 (Tuần 15 — API as a Product & Developer Experience)  
**OpenAPI Spec:** `/api/v1/openapi.yaml` | **Swagger UI:** `/api/v1/swagger-ui.html`

---

## 1. Tổng quan sản phẩm API & Giá trị cho Consumer

**Đặt Sân API** cung cấp nền tảng RESTful đầy đủ cho bài toán tìm kiếm, báo giá, giữ chỗ có chống trùng lịch (idempotency & pessimistic locking), thanh toán, quản lý dịch vụ thuê dụng cụ và hỗ trợ AI (tìm kiếm giọng nói, tóm tắt đánh giá, đánh giá hư hại dụng cụ).

### Đối tượng tích hợp (Target Consumers)
- **Ứng dụng Web / Mobile đặt sân (B2C):** Tìm sân theo khu vực/môn/khung giờ, xem lịch trống theo slot 30 phút, nhận báo giá tức thì và đặt sân không bị double-booking.
- **Hệ thống quản lý chuỗi sân (B2B — Owner Portal):** Quản lý cơ sở, sân, giá giờ thường/cao điểm, xác nhận lịch đặt, giao nhận dụng cụ thuê và đánh giá hư hại bằng AI.
- **Đối tác tích hợp / Sàn dịch vụ thể thao:** Nhúng dữ liệu khả dụng (`availability`), báo giá (`quote v1/v2`) và đặt chỗ vào siêu ứng dụng hoặc ví điện tử.

### Chỉ số đánh giá thành công sản phẩm API (Product KPIs)
| Chỉ số | Mục tiêu | Ý nghĩa |
|---|---|---|
| **Time-to-First-Call (TTFC)** | **< 5 phút** | Thời gian từ lúc developer mở Swagger UI đến khi gọi thành công request đầu tiên. |
| **API Error Rate (`5xx`)** | **< 1%** *(mục tiêu vận hành < 0.5%)* | Đảm bảo độ tin cậy và trải nghiệm tích hợp mượt mà. |
| **Latency (Core Read p95)** | **< 200 ms** *(đo local: 12–15 ms)* | Tốc độ phản hồi cho luồng tìm sân, xem lịch và báo giá. |
| **Adoption & Migration Rate** | Theo dõi tỷ lệ chuyển đổi `X-API-Version: 2` | Đánh giá mức độ tiếp nhận phiên bản mới trước hạn Sunset. |

---

## 2. Quickstart Guide (5 phút tích hợp)

### Thông số chung
- **Base URL (Local):** `http://localhost:8080/api/v1`
- **Tài liệu tương tác (Swagger UI):** `http://localhost:8080/api/v1/swagger-ui.html`
- **Đặc tả OpenAPI 3.1:** `http://localhost:8080/api/v1/openapi.yaml`
- **Health Check:** `GET /api/v1/health` → `200 OK` (`{"status":"UP","aiProvider":"stub"}`)
- **Múi giờ & Thời gian:** Thời gian nghiệp vụ hiểu theo **`Asia/Ho_Chi_Minh` (`+07:00`)**; chuỗi ISO-8601 có offset (vd: `2030-01-02T18:00:00+07:00`). Timestamp trong response `availability`/`quote` dùng chuẩn UTC (`Z`).
- **Đơn vị tiền tệ:** **`VND`** (số nguyên, không có phần thập phân; từ 17:00–22:00 tự động cộng phụ phí cao điểm `100.000 VND/giờ`; sân có cấu hình `weekendPricePerHour` tự động áp dụng đơn giá cuối tuần cho Thứ 7/Chủ nhật trong `GET /courts/{id}/quote` cả bản `v1` và `v2`, fallback về `basePricePerHour` nếu để trống).
- **Năng lực mở rộng trên API `v1` (`openapi.yaml`):**
  - **KYC Chủ sân & Masking (`POST /owner-requests`, `GET /owner-requests/me`):** Hỗ trợ gửi kèm thông tin xác minh (`idCardNumber`, `businessLicenseNumber`, `sportsLicenseNumber`, `bankName`, `bankAccountNumber`, `bankAccountHolder`). Response cho người gửi (`CUSTOMER`) tự động che PII (`idCardNumberMasked`, `bankAccountNumberMasked`); chỉ `ADMIN` xem đầy đủ khi xét duyệt.
  - **Metadata cơ sở & mặt sân (`POST/PUT /venues`, `POST/PUT /courts`):** Hỗ trợ tọa độ (`latitude`, `longitude`), tỷ lệ cọc (`depositPercent`), chính sách hủy (`cancellationPolicy`), loại mặt sân (`surfaceType`) và giá cuối tuần (`weekendPricePerHour`).
  - **Đánh giá hư hại dụng cụ thuê chế độ AI Hybrid (`POST /equipment-rentals/{rentalId}/damage-assessment`):** Khi bật `APP_AI_PROVIDER=hybrid`, `Backend` gọi microservice `CvService` cục bộ (`U2-Net u2netp` + `Siamese ONNX`, `modelName: "cv-u2net-siamese-v1"`) trước; nếu `confidence < 0.75` hoặc `CvService` tạm gián đoạn sẽ tự động fallback sang `Gemini`/`Stub`.
- **Rate Limiting:** Mọi request áp dụng giới hạn Token Bucket (`5 req/phút` cho `/auth/login`, `/auth/register`; `10 req/phút` cho AI; `120 req/phút` mặc định). Theo dõi qua header `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset` và `Retry-After` khi gặp `429`.

### Định dạng lỗi thống nhất (RFC 9457 — `application/problem+json`)
Mọi lỗi `4xx/5xx` đều trả cấu trúc nhất quán:
```json
{
  "type": "urn:keosan:problem:validation-error",
  "title": "Bad Request",
  "status": 400,
  "detail": "Validation failed for 1 field(s): rating.",
  "instance": "/api/v1/reviews/1",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-12-15T10:00:00Z",
  "errors": [
    { "field": "rating", "code": "Max", "message": "Rating must be between 1 and 5.", "rejectedValue": 9 }
  ]
}
```

---

## 3. Hướng dẫn Xác thực (Authentication)

### Bước 1: Đăng ký tài khoản (`POST /auth/register`)
```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "player@example.test",
    "password": "ValidPass123",
    "fullName": "Nguyen Van An",
    "phone": "0901234567"
  }'
```

### Bước 2: Đăng nhập & Lưu cookie refresh (`POST /auth/login`)
```bash
curl -s -c cookies.txt -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"player@example.test","password":"ValidPass123"}'
```
Response mẫu (`200 OK`, kèm cookie `HttpOnly` tên `keosan_refresh` sống 7 ngày):
```json
{
  "data": {
    "tokenType": "Bearer",
    "accessToken": "<ACCESS_TOKEN_15_MIN>",
    "expiresInSeconds": 900,
    "user": { "id": "2", "email": "player@example.test", "fullName": "Nguyen Van An", "role": "CUSTOMER" }
  }
}
```

### Bước 3: Gửi Access Token & Làm mới phiên (`POST /auth/refresh`)
- Gắn header `Authorization: Bearer <ACCESS_TOKEN>` cho mọi endpoint yêu cầu xác thực (vd: `GET /users/me`, `POST /bookings`).
- Khi access token hết hạn sau 15 phút (`401 INVALID_ACCESS_TOKEN`), gọi refresh bằng cookie đã lưu (refresh token sẽ tự động rotate):
```bash
curl -s -b cookies.txt -c cookies.txt -X POST http://localhost:8080/api/v1/auth/refresh
```

---

## 4. Workflow tích hợp End-to-End (6 bước Đặt sân & Thanh toán)

### Bước 1 — Tìm cơ sở theo thành phố (`GET /venues`)
```bash
curl -s "http://localhost:8080/api/v1/venues?city=Hanoi&page=0&size=12"
```
```json
{
  "content": [
    { "id": 1, "name": "San Cau Long Demo", "district": "Cau Giay", "city": "Hanoi", "openTime": "06:00:00", "closeTime": "22:00:00", "status": "ACTIVE" }
  ],
  "totalElements": 1,
  "totalPages": 1,
  "number": 0,
  "size": 12
}
```

### Bước 2 — Xem lịch trống theo ngày (`GET /courts/{courtId}/availability`)
```bash
curl -s "http://localhost:8080/api/v1/courts/1/availability?date=2030-01-02"
```
```json
{
  "courtId": "1",
  "date": "2030-01-02",
  "timezone": "Asia/Ho_Chi_Minh",
  "slotMinutes": 30,
  "slots": [
    { "startTime": "2030-01-02T11:00:00Z", "endTime": "2030-01-02T11:30:00Z", "available": true },
    { "startTime": "2030-01-02T11:30:00Z", "endTime": "2030-01-02T12:00:00Z", "available": true }
  ]
}
```

### Bước 3 — Lấy báo giá (`GET /courts/{courtId}/quote`, khuyên dùng `X-API-Version: 2`)
```bash
curl -s -H "X-API-Version: 2" \
  "http://localhost:8080/api/v1/courts/1/quote?start=2030-01-02T18:00:00%2B07:00&end=2030-01-02T19:00:00%2B07:00"
```
```json
{
  "apiVersion": "2",
  "courtId": "1",
  "startTime": "2030-01-02T11:00:00Z",
  "endTime": "2030-01-02T12:00:00Z",
  "durationMinutes": 60,
  "timezone": "Asia/Ho_Chi_Minh",
  "available": true,
  "baseRate": { "amount": 150000, "currency": "VND" },
  "total": { "amount": 250000, "currency": "VND" },
  "lines": [
    { "startTime": "2030-01-02T11:00:00Z", "endTime": "2030-01-02T11:30:00Z", "price": { "amount": 125000, "currency": "VND" } },
    { "startTime": "2030-01-02T11:30:00Z", "endTime": "2030-01-02T12:00:00Z", "price": { "amount": 125000, "currency": "VND" } }
  ]
}
```

### Bước 4 — Tạo Booking kèm `Idempotency-Key` (`POST /bookings` — Role `CUSTOMER`)
> Gửi cùng `Idempotency-Key` với cùng nội dung sẽ trả lại booking cũ an toàn khi mạng chập chờn; khác nội dung trả `409 Conflict`.
```bash
curl -s -X POST http://localhost:8080/api/v1/bookings \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>" \
  -H "Idempotency-Key: booking-demo-20300102-01" \
  -H "Content-Type: application/json" \
  -d '{
    "court": { "id": 1 },
    "startTime": "2030-01-02T18:00:00+07:00",
    "endTime": "2030-01-02T19:00:00+07:00",
    "note": "Cho thue them 2 vot"
  }'
```
Response mẫu (`201 Created`):
```json
{
  "id": 101,
  "startTime": "2030-01-02T18:00:00",
  "endTime": "2030-01-02T19:00:00",
  "totalPrice": 250000.00,
  "status": "PENDING",
  "expiresAt": "2026-12-15T21:55:00"
}
```

### Bước 5 — Khởi tạo Thanh toán (`POST /bookings/{bookingId}/payments` — Role `CUSTOMER`)
```bash
curl -s -X POST http://localhost:8080/api/v1/bookings/101/payments \
  -H "Authorization: Bearer <CUSTOMER_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"method":"VNPAY"}'
```
Response mẫu (`201 Created`):
```json
{
  "id": 501,
  "amount": 250000.00,
  "method": "VNPAY",
  "status": "PENDING",
  "transactionRef": "PAY-101-..."
}
```

### Bước 6 — Chủ sân Xác nhận Thanh toán (`POST /payments/{paymentId}/confirm` — Role `OWNER`)
```bash
curl -s -X POST http://localhost:8080/api/v1/payments/501/confirm \
  -H "Authorization: Bearer <OWNER_TOKEN>"
```
Response mẫu (`200 OK`):
```json
{
  "id": 501,
  "amount": 250000.00,
  "method": "VNPAY",
  "status": "SUCCESS",
  "paidAt": "2026-12-15T21:26:10"
}
```

---

## 5. Hạn chế hiện tại & Roadmap phát triển (`v1.1` / `v2`)

| Hạng mục | Hiện trạng (`v1.0`) | Lộ trình nâng cấp (`v1.1` / `v2`) |
|---|---|---|
| **Cổng thanh toán thực tế** | `PaymentService` ghi nhận giao dịch trong DB và xác nhận qua `POST /payments/{id}/confirm` (mô phỏng). | Tích hợp **VNPay / MoMo Sandbox**, bổ sung Webhook IPN xác thực chữ ký **HMAC-SHA512** và luồng hoàn tiền tự động (`REFUNDED`). |
| **Đồng bộ UI Frontend cho KYC & Metadata mới** | Backend đã mở đầy đủ API + `openapi.yaml` cho KYC chủ sân (`V006`), tọa độ, chính sách cọc/hủy, mặt sân và giá cuối tuần (tương thích ngược 100%). | Cập nhật form trên Frontend (`Account.jsx`, `Owner.jsx`, `SportsAdmin.jsx`) để người dùng nhập/hiển thị trực tiếp các trường KYC và metadata mới. |
| **Rate Limiting phân tán** | `RateLimitFilter` dùng Token Bucket in-memory (`ConcurrentHashMap`), phù hợp mô hình single-instance. | Chuyển sang **Redis-backed Rate Limiter** (Bucket4j/Redis) để chia sẻ hạn mức đồng bộ khi scale ngang nhiều replica. |
| **Thông báo thời gian thực** | Client chủ động gọi API kiểm tra trạng thái booking/payment. | Bổ sung **WebSocket / Server-Sent Events (SSE)** và Email/Push Notification khi lịch đặt được xác nhận, sắp hết hạn giữ chỗ hoặc hủy. |
| **Quản lý Schema Production** | Đang dùng `ddl-auto=update` kết hợp script SQL tay (`V001..V006`). | Tự động hóa bằng **Flyway** và khóa `spring.jpa.hibernate.ddl-auto=validate` trên production. |
