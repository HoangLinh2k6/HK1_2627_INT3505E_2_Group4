# Kế hoạch Quản lý Vòng đời API (API Lifecycle Plan) — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Mục tiêu:** Chuẩn hóa chiến lược versioning, quy tắc tương thích ngược, quy trình deprecation 180 ngày, quy trình phát hành CI/CD và vận hành SLI/SLO/Rollback cho hệ thống API Đặt Sân.

---

## 1. Chiến lược Versioning & Quy tắc Tương thích

### 1.1. Chiến lược kết hợp (Hybrid Versioning)
Hệ thống áp dụng chiến lược **2 tầng** để vừa đảm bảo rõ ràng ở cấp độ tài nguyên, vừa cho phép tiến hóa mượt theo từng endpoint mà không phải nhân bản toàn bộ codebase:

1. **URI Path Versioning (`/api/v1`) cho Major Version toàn cục:**
   - Cấu hình cố định qua `server.servlet.context-path=/api/v1` trong `application.properties` và `servers: [{ url: /api/v1 }]` trong `openapi.yaml`.
   - Chỉ nâng lên `/api/v2` khi có thay đổi kiến trúc diện rộng ảnh hưởng đồng thời tới nhiều domain cốt lõi (ví dụ: thay đổi hoàn toàn mô hình xác thực hoặc cấu trúc phân trang toàn cục).
2. **Header Versioning (`X-API-Version`) cho tiến hóa cục bộ theo từng endpoint:**
   - Cho phép nâng cấp cấu trúc response/request trên một endpoint cụ thể (ví dụ `GET /api/v1/courts/{courtId}/quote`) trong khi vẫn giữ mặc định `"1"` để đảm bảo **100% backward compatibility** cho toàn bộ consumer hiện có.
   - Server luôn phản hồi header `X-API-Version-Served` ghi rõ phiên bản thực tế đã phục vụ, và trả `400 Bad Request` (`code = "UNSUPPORTED_API_VERSION"`, RFC 9457) nếu client gửi phiên bản không được hỗ trợ.

### 1.2. Phân loại thay đổi: Additive vs. Breaking

| Phân loại | Các thay đổi điển hình | Chính sách áp dụng |
|---|---|---|
| **Additive (Tương thích ngược)** | Thêm endpoint mới; thêm field **tùy chọn** vào request body hoặc query param có giá trị mặc định; thêm field mới vào JSON response; nới lỏng ràng buộc validation; thêm giá trị enum mới (client cần xử lý an toàn). | Phát hành trực tiếp trên phiên bản hiện tại (`v1`), cập nhật `openapi.yaml` và changelog, **không** cần tăng version. |
| **Breaking (Phá vỡ tương thích)** | Đổi tên hoặc xóa field trong response/request; đổi kiểu dữ liệu (vd: từ số nguyên `totalPrice: 300000` sang object `total: { amount: 300000, currency: "VND" }`); thêm field bắt buộc mới trong request; siết chặt validation; thay đổi ngữ nghĩa HTTP status code; xóa endpoint. | **Bắt buộc** mở phiên bản mới (qua `X-API-Version: 2` hoặc `/api/v2`), duy trì song song bản cũ và kích hoạt lộ trình Deprecation 180 ngày. |

#### Dẫn chứng thực tế cho thay đổi Additive (tương thích ngược 100%) vừa triển khai
Migration `Backend/migrations/V006__owner_kyc_and_venue_metadata.sql` áp dụng nguyên tắc **expand-and-contract** (chỉ thêm cột `NULL` hoặc có giá trị mặc định) kèm các field tùy chọn trên API `v1`:
- **`POST /owner-requests`:** Bổ sung nhóm trường KYC tùy chọn (`idCardNumber`, `businessLicenseNumber`, `sportsLicenseNumber`, `bankName`, `bankAccountNumber`, `bankAccountHolder`). Client/Frontend cũ gửi payload 3 trường (`businessName`, `phone`, `note`) vẫn hoạt động bình thường (`kycComplete: false`) mà không cần sửa một dòng code nào.
- **`POST/PUT /venues`:** Bổ sung `latitude`, `longitude`, `depositPercent`, `cancellationPolicy` (tùy chọn).
- **`POST/PUT /courts` & `GET /courts/{id}/quote`:** Bổ sung `surfaceType` và `weekendPricePerHour` (tùy chọn). Khi `weekendPricePerHour == null`, `CourtSchedule` tự động fallback về `basePricePerHour` cho Thứ 7/Chủ nhật; consumer mới có thể khai thác ngay báo giá cuối tuần trên cả `quote v1` và `quote v2`.

---

## 2. Kịch bản Minh họa Thực tế: Tiến hóa `v1 → v2` trên `GET /api/v1/courts/{courtId}/quote`

Kịch bản này đã được triển khai trực tiếp trong `CourtController.getQuote()`, mô tả trong `Backend/src/main/resources/static/openapi.yaml` và kiểm chứng tự động tại `QuoteVersioningApiTests` (3/3 PASS).

### 2.1. So sánh Payload `v1` và `v2`

| Tiêu chí | Phiên bản `v1` (Mặc định) | Phiên bản `v2` (`X-API-Version: 2`) |
|---|---|---|
| **Biểu diễn tiền tệ** | Số nguyên/số thực rời rạc (`totalPrice: 300000`, `currency: "VND"`, `lines[].amount: 150000`) | Đối tượng tiền tệ chuẩn hóa `Money` (`{ "amount": 300000, "currency": "VND" }`) cho `total`, `baseRate` và `lines[].price` |
| **Thông tin ngữ cảnh** | Không có `timezone`, không có `apiVersion`, không trả `baseRate` | Bổ sung `timezone: "Asia/Ho_Chi_Minh"`, `apiVersion: "2"`, `baseRate` |
| **Lifecycle Headers** | `X-API-Version-Served: 1`, `Deprecation: true`, `Sunset: Wed, 30 Jun 2027 23:59:59 GMT`, `Link: </api/v1/courts/{id}/quote>; rel="successor-version"` | `X-API-Version-Served: 2` (không gắn `Deprecation`/`Sunset`) |

### 2.2. Ví dụ `curl` Request & Response thực tế

#### Gọi `v1` (mặc định — giữ nguyên 100% tương thích cũ + gắn cảnh báo deprecation)
```bash
curl -i "http://localhost:8080/api/v1/courts/12/quote?start=2030-01-02T17:00:00%2B07:00&end=2030-01-02T18:00:00%2B07:00"
```
```http
HTTP/1.1 200 OK
Content-Type: application/json
X-API-Version-Served: 1
Deprecation: true
Sunset: Wed, 30 Jun 2027 23:59:59 GMT
Link: </api/v1/courts/12/quote>; rel="successor-version"

{
  "courtId": "12",
  "startTime": "2030-01-02T10:00:00Z",
  "endTime": "2030-01-02T11:00:00Z",
  "durationMinutes": 60,
  "currency": "VND",
  "totalPrice": 300000,
  "available": true,
  "lines": [
    { "startTime": "2030-01-02T10:00:00Z", "endTime": "2030-01-02T10:30:00Z", "amount": 150000 },
    { "startTime": "2030-01-02T10:30:00Z", "endTime": "2030-01-02T11:00:00Z", "amount": 150000 }
  ]
}
```

#### Gọi `v2` (opt-in qua header `X-API-Version: 2`)
```bash
curl -i -H "X-API-Version: 2" \
  "http://localhost:8080/api/v1/courts/12/quote?start=2030-01-02T17:00:00%2B07:00&end=2030-01-02T18:00:00%2B07:00"
```
```http
HTTP/1.1 200 OK
Content-Type: application/json
X-API-Version-Served: 2

{
  "apiVersion": "2",
  "courtId": "12",
  "startTime": "2030-01-02T10:00:00Z",
  "endTime": "2030-01-02T11:00:00Z",
  "durationMinutes": 60,
  "timezone": "Asia/Ho_Chi_Minh",
  "available": true,
  "baseRate": { "amount": 200000, "currency": "VND" },
  "total": { "amount": 300000, "currency": "VND" },
  "lines": [
    { "startTime": "2030-01-02T10:00:00Z", "endTime": "2030-01-02T10:30:00Z", "price": { "amount": 150000, "currency": "VND" } },
    { "startTime": "2030-01-02T10:30:00Z", "endTime": "2030-01-02T11:00:00Z", "price": { "amount": 150000, "currency": "VND" } }
  ]
}
```

#### Gọi phiên bản không hợp lệ (`X-API-Version: 99`)
```http
HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{
  "type": "urn:keosan:problem:unsupported-api-version",
  "title": "Bad Request",
  "status": 400,
  "detail": "Unsupported X-API-Version '99'. Supported versions for GET /courts/{courtId}/quote are: 1, 2.",
  "instance": "/api/v1/courts/12/quote",
  "code": "UNSUPPORTED_API_VERSION",
  "timestamp": "2026-12-15T10:00:00Z",
  "errors": [
    { "field": "X-API-Version", "code": "UNSUPPORTED_VERSION", "message": "Supported versions are 1 and 2.", "rejectedValue": "99" }
  ]
}
```

### 2.3. Lộ trình Deprecation 4 Pha (Chuẩn 180 ngày)

| Pha | Mốc thời gian | Hành động kỹ thuật | Kênh thông báo Consumer |
|---|---|---|---|
| **1. Announce** | Ngày `T` | Phát hành `v2` song song `v1`, cập nhật `openapi.yaml`, công bố Migration Guide & Changelog. | Email kỹ thuật tới đối tác, release notes trên GitHub, ghi chú trên Swagger UI. |
| **2. Coexist & Warn** | `T` → `T + 120` ngày | Mọi response `v1` trả kèm `Deprecation: true`, `Sunset: <HTTP-date>` (RFC 8594) và `Link: <...>; rel="successor-version"`. Theo dõi tỷ lệ traffic `X-API-Version-Served: 1` qua log. | Tự động cảnh báo qua response headers; gửi báo cáo nhắc chuyển đổi tại mốc `T + 60` và `T + 120`. |
| **3. Restrict (Brownout)** | `T + 120` → `T + 180` ngày | Ngừng cấp quyền truy cập `v1` cho consumer mới; thực hiện brownout định kỳ (vd: 15 phút/tuần trả `410`) để phát hiện sớm client quên nâng cấp. | Cảnh báo khẩn cho các consumer còn traffic `v1 > 0`. |
| **4. Sunset (Decommission)** | Sau `T + 180` ngày (`30/06/2027`) | Ngừng phục vụ `v1`, trả **`410 Gone`** (`application/problem+json`, `code = "API_VERSION_SUNSET"`) chỉ dẫn chuyển sang `X-API-Version: 2`; dọn mã nguồn cũ sau 30 ngày ổn định. | Thông báo chính thức hoàn tất ngừng hỗ trợ. |

---

## 3. Quy trình Release, Vận hành & Khắc phục sự cố

### 3.1. Pipeline CI/CD (`.github/workflows/backend-ci-cd.yml`)
Luồng phát hành tự động hoàn toàn khi có Pull Request hoặc Push vào nhánh `main` (với path `Backend/**`):

```text
Push / PR (main)
   │
   ▼
[Job 1: Test Backend — ubuntu-latest, JDK 21 Temurin]
   └─ mvn -B test -Dtest='!BookingMysqlTests,!BackendApplicationTests' (80/80 tests)
   │
   ▼ (chỉ chạy khi push vào main & Job 1 PASS)
[Job 2: Build, Push & Deploy Backend]
   ├─ Validate secrets (DOCKERHUB_USERNAME, DOCKERHUB_TOKEN, RENDER_DEPLOY_HOOK)
   ├─ Docker Buildx multi-stage (Backend/Dockerfile)
   ├─ Push 2 tag lên Docker Hub:
   │    • <user>/datsan-be:latest
   │    • <user>/datsan-be:<github.sha>  (immutable tag phục vụ rollback)
   └─ Trigger Render Deploy Hook (curl -fsS -X POST "$RENDER_DEPLOY_HOOK")
```

### 3.2. SLI / SLO / Error Budget

| Chỉ số (SLI) | Mục tiêu (SLO) | Error Budget (tháng 30 ngày) | Công cụ / Nguồn đo |
|---|---|---|---|
| **Availability** (tỷ lệ request không trả `5xx` trên tổng request hợp lệ) | **99.5%** | Tối đa ~3.6 giờ downtime / tháng | Probe định kỳ `GET /api/v1/health` + log status từ `RequestLoggingFilter` |
| **Latency (Core Read Endpoints)** (`GET /venues`, `GET /courts/*/availability`, `GET /courts/*/quote`) | **p95 < 200 ms** *(hiện đo local: 12–15 ms)* | Tối đa 5% request vượt ngưỡng | `durationMs` trong `RequestLoggingFilter` & Locust benchmark định kỳ |
| **Error Rate (5xx)** | **< 0.5%** | — | Đếm log mức `ERROR` (`status >= 500`) |

### 3.3. Giám sát (RED & USE) và Quy trình Rollback

- **RED Method (tầng API/Service):**
  - **Rate:** số request/giây theo nhóm endpoint (kết hợp đếm `429` từ `RateLimitFilter` để phát hiện tấn công hoặc traffic đột biến).
  - **Errors:** tỷ lệ `4xx` (lỗi client/auth) và `5xx` (lỗi server/DB/AI provider `503`).
  - **Duration:** phân vị `p50 / p95 / p99` của `durationMs` từ `RequestLoggingFilter`.
- **USE Method (tầng Hạ tầng DB & Container):**
  - **Utilization:** % CPU/RAM container Render, số kết nối active trên Aiven MySQL / HikariCP pool.
  - **Saturation:** độ dài hàng đợi kết nối DB (`HikariPool` pending threads), slow queries.
  - **Errors:** connection timeout, deadlock, lỗi disk/network.
- **Quy trình Rollback sự cố (< 5 phút):**
  1. Xác định commit/image ổn định gần nhất thông qua tag bất biến `<user>/datsan-be:<previous_github_sha>` trên Docker Hub.
  2. Retag `<previous_github_sha>` thành `latest` (hoặc chọn trực tiếp image SHA cũ trong Render Dashboard) và kích hoạt lại `RENDER_DEPLOY_HOOK` (hoặc `Rollback` trực tiếp trên Render).
  3. Kiểm tra `GET /api/v1/health` trả `200 UP` và chạy smoke test (Postman/Newman) trên các luồng cốt lõi.
  4. **Lưu ý DB migration:** Mọi migration (`V001..V006`) đều thiết kế theo nguyên tắc **expand-and-contract** (chỉ thêm cột nullable / thêm index, không xóa cột đang dùng) để bản code cũ vẫn chạy an toàn ngay khi rollback mà không cần hạ cấp schema.

### 3.4. Vận hành đa dịch vụ (Multi-service: `Backend` + `CvService`)
- **`CvService/`** (FastAPI + `u2netp` ONNX + `SiameseDamageNet` ONNX) được đóng gói và triển khai độc lập qua `CvService/Dockerfile` (image `python:3.12-slim`, chạy dưới tài khoản **non-root `appuser`**, không mang theo PyTorch lúc runtime để tối ưu dung lượng và RAM).
- **Health probe độc lập:** `GET /health` trên `CvService` (`:8001`) trả trạng thái sẵn sàng của model (`siameseModelLoaded`, `rembgModel: "u2netp"`), tách biệt hoàn toàn với `GET /api/v1/health` của `Backend`.
- **Cơ chế Graceful Degradation (không downtime khi bảo trì `CvService`):** Khi `Backend` chạy ở chế độ `APP_AI_PROVIDER=hybrid`, mọi sự cố mạng, timeout (`5s`), bảo trì/tắt `CvService` hoặc ảnh mờ (`confidence < 0.75`) đều được `HybridAiProviderClient` ghi log cảnh báo rõ lý do (`low_confidence` / `cv_unavailable`) và tự động chuyển sang provider dự phòng (`Gemini` hoặc `Stub`), giúp tính năng đánh giá hư hại vẫn phục vụ liên tục `200 OK`.
