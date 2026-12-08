# Báo cáo Kiểm thử Backend — Tuần 14 (Đặt Sân)

## 1. Tổng quan kết quả kiểm thử Offline

- **Lệnh tái hiện:**
  ```powershell
  cd Backend
  .\mvnw.cmd clean test '-Dtest=!BookingMysqlTests,!BackendApplicationTests'
  ```
- **Tổng số test class đã chạy:** `9`
- **Tổng số test case:** `53`
- **Kết quả:** `53 PASS` / `0 FAIL` / `0 ERROR` / `0 SKIPPED` (tỷ lệ đạt **100%**)
- **Báo cáo coverage (JaCoCo 0.8.13):** `Backend/target/site/jacoco/index.html` và `Backend/target/site/jacoco/jacoco.xml` (phân tích `131` class).

---

## 2. Chi tiết theo từng Test Suite

| Test Class | Nhóm chức năng | Số case | Kết quả | Kịch bản chính đã phủ (Happy Path, Negative, RBAC, RFC 9457) |
|---|---|---:|---|---|
| `AiFeaturesApiTests` | Health & 3 AI Endpoints | 15 | PASS (15/15) | `GET /health` (`200`), Voice Search (`200`, strip `;codecs=opus`, thiếu/rỗng/sai MIME/`>5MB` → `400`, sanitize `sportId`/giá âm, AI lỗi → `503`), Review Summary (`404`, `<3` review → `INSUFFICIENT_DATA`, cache miss/hit/snapshot mismatch, graceful degradation `stale=true` vs `503`), Damage Assessment (`401`/`403`/non-owner `404`, thiếu ảnh → `422 INCOMPLETE_RENTAL_PHOTOS`, `POST` cache + `force=true`, `GET` `200`/`404`). |
| `AiProviderClientTests` | AI Core Client & Key Rotation | 9 | PASS (9/9) | Round-Robin xoay vòng 6 API key (`slot X/6`, không lộ raw key), `503` khi thiếu key, parse CSV keys, `StubAiProviderClient` cho cả 3 nghiệp vụ, `GeminiAiProviderClient` qua `MockRestServiceServer` (`x-goog-api-key`, base64 `inlineData`, failover `429` sang key 2, toàn bộ `429` → `503` không lộ key), `AiClientConfiguration`, `GlobalExceptionHandler` RFC 9457 (`503`/`422`). |
| `ErrorResponseApiTests` | RFC 9457 & OpenAPI Contract | 9 | PASS (9/9) | Chuẩn `application/problem+json` cho `401`/`403`/`400`/`409`/`415`/`500`, sanitize mật khẩu trong `FieldError`, ẩn chi tiết SQL nội bộ, parse hợp lệ 3 file OpenAPI (`openapi.yaml`, `openapi-booking.yaml`, `openapi-services.yaml`) và kiểm tra schema `ApiError`/`FieldError`. |
| `AuthApiTests` | Xác thực & RBAC | 5 | PASS (5/5) | Đăng ký/đăng nhập JWT + Refresh cookie rotation, `401`/`403` phân quyền role, kiểm tra origin/cookie. |
| `PaymentAndMetadataApiTests` | Thanh toán & Metadata | 4 | PASS (4/4) | Vòng đời thanh toán (`CASH`/`VNPAY`), validation tham số và metadata sân/cơ sở. |
| `AddonServiceTests` | Dịch vụ & Thuê dụng cụ | 4 | PASS (4/4) | Nghiệp vụ đặt dịch vụ bổ sung, kiểm tồn kho, giao nhận dụng cụ. |
| `CloudinaryRentalPhotosTests` | Lưu trữ ảnh Cloudinary | 3 | PASS (3/3) | Upload ảnh `authenticated` với SHA-256, tạo signed link hết hạn sau 5 phút, tải ảnh & sanitize lỗi `502` không lộ secret. |
| `AddonApiTests` | API Dịch vụ & Ảnh thuê | 2 | PASS (2/2) | Endpoint dịch vụ booking và upload/tải ảnh thuê dụng cụ kèm phân quyền. |
| `CourtScheduleTests` | Lịch sân & Tính giá | 2 | PASS (2/2) | Khung giờ 30 phút, tính giá theo giờ cao điểm/thường và phát hiện trùng lịch. |

---

## 3. Chỉ số JaCoCo Code Coverage (Đo trực tiếp từ `jacoco.xml`)

### Toàn cục (Offline Test Suite)

| Chỉ số | Covered / Total | Tỷ lệ |
|---|---:|---:|
| **Instruction** | 7,707 / 13,941 | **55.28%** |
| **Branch** | 511 / 1,442 | **35.44%** |
| **Line** | 1,368 / 2,520 | **54.29%** |
| **Method** | 326 / 568 | **57.39%** |

### Theo Package chính

| Package | Instruction | Branch | Line | Method |
|---|---:|---:|---:|---:|
| `group4.backend.soa.config` | 100.00% (106/106) | 100.00% (4/4) | 100.00% (14/14) | 100.00% (3/3) |
| `group4.backend.soa.ai.controller` | 100.00% (25/25) | — | 100.00% (4/4) | 100.00% (4/4) |
| `group4.backend.soa.ai.dto` | 100.00% (192/192) | — | 100.00% (8/8) | 100.00% (8/8) |
| `group4.backend.soa.ai.config` | 95.62% (131/137) | 80.00% (8/10) | 97.56% (40/41) | 95.24% (20/21) |
| `group4.backend.soa.auth` | 87.56% (1,605/1,833) | 50.71% (71/140) | 82.93% (238/287) | 89.55% (60/67) |
| `group4.backend.soa.ai.service` | 86.46% (1,207/1,396) | 52.88% (110/208) | 86.13% (267/310) | 94.59% (35/37) |
| `group4.backend.soa.ai.client` | 81.21% (726/894) | 51.14% (45/88) | 82.86% (145/175) | 100.00% (29/29) |
| `group4.backend.soa.error` | 56.54% (1,076/1,903) | 39.59% (116/293) | 55.22% (201/364) | 70.42% (50/71) |
| `group4.backend.soa.service` | 33.91% (1,759/5,188) | 21.71% (127/585) | 34.07% (325/954) | 32.63% (62/190) |
| `group4.backend.soa.controller` | 33.38% (438/1,312) | 27.63% (21/76) | 34.58% (83/240) | 32.43% (24/74) |

---

## 4. Các lỗi & cải tiến kỹ thuật đã xử lý (theo lịch sử Git)

- `1b36c60` — Chuẩn bị kiến trúc và nền tảng AI features (Phase 1 & Phase 2: JPA entities có `@Id` tường minh tương thích Aiven `sql_require_primary_key=ON`, multi-key rotation, 3 AI endpoints và `AiServiceException`).
- `c97d405` — Tập trung hóa logic kiểm tra dữ liệu đầu vào vào `Validators.java`, tránh lặp code validation rải rác ở controller.
- `b3d43c1` — Chuẩn hóa `PageRequest` / phân trang thống nhất trên toàn bộ các endpoint danh sách.
- `f2a93ef` — Đồng bộ Postman Collection, cập nhật OpenAPI và thống nhất thương hiệu `Đặt Sân`.
- `c5bd058` — Gộp các lớp service/impl dư thừa và chuẩn hóa response lỗi chi tiết theo RFC 9457 (`application/problem+json`).
- `06a88f6` — Hoàn thiện vòng đời thanh toán và lưu trữ metadata V004.
- `bde30ea` — Loại bỏ truy vấn N+1 bằng `@EntityGraph` và tối ưu endpoint truy vấn hàng loạt.
- **Khắc phục trong Phase 2/3:** Khôi phục chuẩn mã hóa UTF-8 cho `openapi.yaml` (tránh lỗi ký tự đặc biệt khi SnakeYAML parse), thêm `RequestLoggingFilter` an toàn không log header nhạy cảm và `GET /api/v1/health` phục vụ cloud probe.

---

## 5. Phạm vi Offline Tests vs. MySQL Integration Tests

- **Offline Tests (`-Dtest=!BookingMysqlTests,!BackendApplicationTests`):** Chạy hoàn toàn cục bộ bằng `MockMvc`, `MockRestServiceServer` và Mockito, không kết nối MySQL hay dịch vụ ngoài (Cloudinary/Gemini). An toàn tuyệt đối cho CI/CD và quá trình phát triển hàng ngày.
- **MySQL Integration Tests (`BookingMysqlTests`, `BackendApplicationTests`):** Được tách riêng và **không chạy mặc định** để bảo vệ dữ liệu production/demo trên Aiven MySQL. Khi cần chạy kiểm thử tích hợp DB thật, sử dụng một database MySQL cục bộ riêng có tiền tố `booking_test_` (VD: `booking_test_local` như log chạy tại `docs/Week13/Test.txt`) thông qua biến môi trường `BOOKING_TEST_MYSQL_URL`, `BOOKING_TEST_MYSQL_USER`, `BOOKING_TEST_MYSQL_PASSWORD`.
