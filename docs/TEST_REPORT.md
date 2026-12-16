# Báo cáo Kiểm thử Tự động & Độ phủ Mã nguồn (`TEST_REPORT`) — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Ngày ghi nhận chạy thực tế:** `2026-12-16`  
**Phạm vi:** Tổng hợp kết quả kiểm thử tự động offline trên 3 thành phần (`Backend`, `CvService`, `Frontend`), độ phủ mã nguồn JaCoCo `0.8.13` và phân tích vùng chưa được kiểm thử (Coverage Gap).  
**Nguyên tắc:** 100% số liệu trong tài liệu này được trích trực tiếp từ log thực thi thực tế và file báo cáo `Backend/target/surefire-reports/TEST-*.xml`, `Backend/target/site/jacoco/jacoco.xml`.

---

## 1. Tổng hợp kết quả chạy Automated Testing

### 1.1. Tổng quan theo thành phần

| Thành phần | Suite / Công cụ | Kết quả | Thời gian thực thi | Ghi chú |
|---|---|---|---|---|
| **Backend (Java 21 / Spring Boot 4.1.2)** | Maven Surefire (`14` test class offline, loại trừ `BookingMysqlTests` & `BackendApplicationTests`) | **80 / 80 PASS** (`0` fail, `0` error, `0` skip) | `31.478 s` (tổng Maven build + JaCoCo) | `BUILD SUCCESS`, JaCoCo phân tích `149` classes |
| **CvService (Python 3.10.11 / FastAPI)** | `pytest 9.2.0` (`CvService/tests/test_pipeline.py`) | **4 / 4 PASS** (`0` fail, `2` deprecation warnings) | `2.11 s` | Chạy thật `u2netp` + `siamese_damage.onnx` + FastAPI `TestClient` |
| **Frontend Unit & Adapter Tests (Node.js)** | `npm test` (`node --test tests/*.test.js` — `4` file test) | **23 / 23 PASS** (`0` fail, `0` skip) | `1209.13 ms` | Gồm adapter, proxy, booking, addon, auth, KYC V006, AI, contract |
| **Frontend OpenAPI Contract Check** | `npm run contract:check` (`scripts/check-contract.js`) | **PASS** | `< 1 s` | `42 operations` hợp lệ (bao gồm callback reserved phía backend) |
| **Tổng cộng** | **3 thành phần + Contract Check** | **107 / 107 test PASS + Contract PASS** | — | Không có lỗi hồi quy (regression) |

### 1.2. Chi tiết theo từng Test Class / Suite

#### A. Backend Offline Suite (`80 / 80 PASS` — nguồn: `Backend/target/surefire-reports/TEST-*.xml`)

| STT | Test Class | Phân nhóm | Số case | Pass | Fail / Err / Skip | Thời gian | Phạm vi kiểm thử chính |
|---:|---|---|---:|---:|---:|---:|---|
| 1 | `group4.backend.soa.AiFeaturesApiTests` | Functional / AI | 15 | 15 | 0 / 0 / 0 | 5.480 s | Health & 3 tính năng AI: Voice Search, Review Summary, Damage Assessment |
| 2 | `group4.backend.soa.AiProviderClientTests` | Functional / AI | 9 | 9 | 0 / 0 / 0 | 0.147 s | Gemini client (mock HTTP), xoay vòng API key, stub fallback & xử lý lỗi |
| 3 | `group4.backend.soa.error.ErrorResponseApiTests` | Functional / Contract | 9 | 9 | 0 / 0 / 0 | 0.988 s | Chuẩn lỗi RFC 9457 (`application/problem+json`), sanitize phản hồi & OpenAPI |
| 4 | `group4.backend.soa.controller.OwnerUpgradeApiTests` | Functional / KYC & PII | 9 | 9 | 0 / 0 / 0 | 0.511 s | Nâng cấp CUSTOMER → OWNER, KYC (`V006`), PII masking theo vai trò, backward compatibility |
| 5 | `group4.backend.soa.ai.HybridAiProviderClientTests` | Functional / Hybrid AI | 6 | 6 | 0 / 0 / 0 | 3.704 s | Chế độ `hybrid`: CV trực tiếp (`confidence >= 0.75`), fallback `low_confidence` & `cv_unavailable`, gửi `X-Internal-Api-Key` |
| 6 | `group4.backend.soa.auth.AuthApiTests` | Security / Auth & RBAC | 5 | 5 | 0 / 0 / 0 | 2.112 s | Đăng ký/đăng nhập, Bearer JWT, refresh cookie rotation, phân quyền RBAC |
| 7 | `group4.backend.soa.SecurityAuditApiTests` | Security (OWASP API Top 10) | 4 | 4 | 0 / 0 / 0 | 0.421 s | BOLA (API1), Broken Auth (API2), Input Validation (API3), BFLA (API5) |
| 8 | `group4.backend.soa.controller.PaymentAndMetadataApiTests` | Functional / Payment | 4 | 4 | 0 / 0 / 0 | 1.016 s | Vòng đời thanh toán (`CASH` / `VNPAY`) và metadata sân/cơ sở (`V004`) |
| 9 | `group4.backend.soa.service.AddonServiceTests` | Functional / Add-on | 4 | 4 | 0 / 0 / 0 | 0.239 s | Dịch vụ bổ sung, kiểm tồn kho dụng cụ, giao/nhận dụng cụ |
| 10 | `group4.backend.soa.booking.CourtScheduleTests` | Functional / Pricing | 4 | 4 | 0 / 0 / 0 | 0.012 s | Slot 30 phút, giá cao điểm/thường, giá cuối tuần T7/CN & kiểm tra trùng lịch |
| 11 | `group4.backend.soa.RateLimitAndSecurityHeadersApiTests` | Rate Limit & Security Headers | 3 | 3 | 0 / 0 / 0 | 0.411 s | Token Bucket rate limit trả `429`, miễn trừ `/health`, Security Headers & `Cache-Control: no-store` |
| 12 | `group4.backend.soa.QuoteVersioningApiTests` | API Versioning | 3 | 3 | 0 / 0 / 0 | 0.344 s | Versioning `v1`/`v2` trên `GET /courts/{id}/quote`, header `Deprecation`/`Sunset`/`Link`, lỗi `UNSUPPORTED_API_VERSION` |
| 13 | `group4.backend.soa.service.CloudinaryRentalPhotosTests` | Functional / Media | 3 | 3 | 0 / 0 / 0 | 0.020 s | Upload ảnh thuê dụng cụ chế độ `authenticated`, SHA-256 checksum, signed URL |
| 14 | `group4.backend.soa.controller.AddonApiTests` | Functional / Add-on API | 2 | 2 | 0 / 0 / 0 | 0.641 s | Endpoint dịch vụ booking & upload/tải ảnh thuê dụng cụ |
| | **Tổng Backend Offline** | **14 test classes** | **80** | **80** | **0 / 0 / 0** | **16.046 s** *(tổng test)* | **100% PASS** |

*(Lưu ý: 2 test class tích hợp cần DB thật là `BookingMysqlTests` và `BackendApplicationTests` được loại trừ chủ động khỏi lệnh offline — xem chi tiết ở Mục 3).*

#### B. CvService Suite (`4 / 4 PASS` — `CvService/tests/test_pipeline.py`)

| STT | Test Case | Phân nhóm | Kết quả |
|---:|---|---|---|
| 1 | `test_quality_gate_penalizes_blurry_and_dark_images_below_threshold` | CvService / Quality Gate | PASS |
| 2 | `test_foreground_segmenter_standard_and_fallback_branches` | CvService / U2-Net (`u2netp`) | PASS |
| 3 | `test_siamese_onnx_evaluator_runs_on_exported_model` | CvService / ONNX Inference | PASS |
| 4 | `test_fastapi_endpoints_health_auth_and_validation` | CvService / API & Auth (`X-Internal-Api-Key`) | PASS |

#### C. Frontend Test & Contract Suite (`23 / 23 PASS` + `contract:check PASS`)

| File / Lệnh | Phân nhóm | Kết quả | Phạm vi chính |
|---|---|---|---|
| `Frontend/tests/addons-and-client.test.js` | Functional / Client & Add-on | PASS | Vòng đời add-on, FormData upload, blob download, tự động refresh token khi `401` |
| `Frontend/tests/api-proxy.test.js` | Proxy & Security | PASS | Dev proxy giữ prefix `/api/v1`; Cloudflare Pages proxy chuyển cookie & chặn cross-site auth |
| `Frontend/tests/backend-compat.test.js` | Backend Adapter & KYC V006 | PASS | `/auth/*`, `Idempotency-Key`, 16 endpoint add-on/photo, RFC 9457, metadata V004, AI, KYC V006 & last-3 masking |
| `Frontend/tests/frontend.test.js` | Functional & Contract Compliance | PASS | Tìm kiếm sân, báo giá/trống lịch, booking/hủy/thanh toán, review, RBAC, AI, xác thực toàn bộ 41 frontend operations khớp contract |
| `npm run contract:check` | OpenAPI Contract | PASS | Xác nhận Frontend OpenAPI draft hợp lệ với **42 operations** (gồm 1 callback backend-only) |

---

## 2. Độ phủ mã nguồn JaCoCo (Backend)

Số liệu trích xuất trực tiếp từ `Backend/target/site/jacoco/jacoco.xml` (JaCoCo `0.8.13`, phân tích **149 classes** trên 80 test offline vừa chạy):

| Package | Instruction (Covered / Total) | Branch (Covered / Total) | Line (Covered / Total) | Method (Covered / Total) |
|---|---:|---:|---:|---:|
| `group4.backend.soa.ai.controller` | 100.00% (25 / 25) | — *(không có nhánh)* | 100.00% (4 / 4) | 100.00% (4 / 4) |
| `group4.backend.soa.ai.dto` | 100.00% (204 / 204) | — *(không có nhánh)* | 100.00% (10 / 10) | 100.00% (9 / 9) |
| `group4.backend.soa.config` | 96.75% (655 / 677) | 74.68% (59 / 79) | 95.89% (140 / 146) | 100.00% (28 / 28) |
| `group4.backend.soa.ai.config` | 92.22% (237 / 257) | 72.22% (13 / 18) | 97.26% (71 / 73) | 97.06% (33 / 34) |
| `group4.backend.soa.enums` | 90.91% (210 / 231) | — *(không có nhánh)* | 94.12% (16 / 17) | 90.91% (10 / 11) |
| `group4.backend.soa.auth` | 89.41% (1,765 / 1,974) | 56.33% (89 / 158) | 84.98% (266 / 313) | 93.15% (68 / 73) |
| `group4.backend.soa.dto` | 86.57% (406 / 469) | 62.50% (25 / 40) | 87.50% (49 / 56) | 71.43% (15 / 21) |
| `group4.backend.soa.ai.service` | 85.17% (1,218 / 1,430) | 51.83% (113 / 218) | 84.91% (270 / 318) | 92.11% (35 / 38) |
| `group4.backend.soa.entity` | 85.00% (85 / 100) | 45.00% (9 / 20) | 88.00% (22 / 25) | 100.00% (13 / 13) |
| `group4.backend.soa.ai.client` | 83.54% (1,122 / 1,343) | 51.54% (67 / 130) | 84.13% (228 / 271) | 100.00% (41 / 41) |
| `group4.backend.soa.error` | 54.93% (1,142 / 2,079) | 39.29% (132 / 336) | 55.86% (224 / 401) | 70.83% (51 / 72) |
| `group4.backend.soa.controller` | 47.83% (815 / 1,704) | 35.85% (38 / 106) | 47.85% (145 / 303) | 43.02% (37 / 86) |
| `group4.backend.soa.service` | 36.22% (2,024 / 5,588) | 22.22% (146 / 657) | 36.10% (378 / 1,047) | 34.98% (71 / 203) |
| `group4.backend.soa` | 3.45% (3 / 87) | 0.00% (0 / 8) | 6.67% (1 / 15) | 50.00% (1 / 2) |
| `group4.backend.soa.repository` | 0.00% (0 / 345) | 0.00% (0 / 10) | 0.00% (0 / 57) | 0.00% (0 / 26) |
| **TỔNG CỘNG (149 classes)** | **60.02% (9,911 / 16,513)** | **38.82% (691 / 1,780)** | **59.69% (1,824 / 3,056)** | **62.93% (416 / 661)** |

**Nhận xét nhanh:** Các tầng bảo mật (`config`, `auth`), chuẩn lỗi/DTO (`dto`, `enums`) và toàn bộ module AI (`ai.controller`, `ai.dto`, `ai.config`, `ai.service`, `ai.client`) đều đạt độ phủ Instruction từ **83.5% – 100%**. Tỷ lệ chung ở mức **60.02%** chủ yếu do nhóm class gắn trực tiếp với MySQL/JPA không chạy trong offline `@WebMvcTest` suite.

---

## 3. Phân tích phần CHƯA được kiểm thử (Coverage Gap)

| Vùng / Class chưa được cover trong Offline Suite | Độ phủ hiện tại (JaCoCo) | Lý do chưa cover | Mức độ rủi ro | Biện pháp kiểm soát hiện tại & hướng khắc phục |
|---|---|---|---|---|
| **Tầng DB / JPA thật:** `BookingService` (510 instr), `VenueSearch` (597 instr), `CourtService` (384 instr), `AddonStore` (345 instr), `VenueService` (229 instr), `SportTypeService` (113 instr), `ReviewService` (92 instr), `UserService` (46 instr) | **0.0%** | Suite offline dùng `@WebMvcTest` + `@MockitoBean` để chạy nhanh, độc lập DB. Suite tích hợp thật `BookingMysqlTests` yêu cầu biến môi trường `BOOKING_TEST_MYSQL_URL` khớp schema `booking_test_<suffix>` (cùng `BackendApplicationTests` cần kết nối datasource) nên bị loại trừ khi chạy offline. | **Cao** (truy vấn SQL/JPQL, pessimistic locking, ràng buộc FK, transaction rollback) | **Hiện tại:** Đã có sẵn `BookingMysqlTests` (kiểm tra đồng thời, lock, hold expiry, JPA trên MySQL thật) + đã kiểm chứng thực tế truy vấn `VenueSearch` trong môi trường local DB khi chạy Load Test (5,376 reqs, 0% lỗi). **Khắc phục:** Thêm job CI với MySQL 8 service container / Testcontainers để tự động chạy `BookingMysqlTests` + viết thêm `@DataJpaTest` cho `VenueSearch` và `AddonStore`. |
| **Nhánh gọi dịch vụ ngoài (Live External I/O):** `CloudinaryRentalPhotoDownloader` (66 instr), nhánh live Google Gemini API, nhánh gọi HTTP sống sang `CvService` | `CloudinaryRentalPhotoDownloader`: **0.0%**; `ai.client`: **51.54% branch** | Không gọi API thật (Gemini, Cloudinary) trong unit test để tránh phụ thuộc mạng, lộ/hết quota và flake trên CI. | **Trung bình** (thay đổi payload/status từ bên thứ 3, timeout mạng) | **Hiện tại:** Đã kiểm thử hợp đồng HTTP bằng `MockRestServiceServer` (`AiProviderClientTests`), kiểm thử fallback `low_confidence` & `cv_unavailable` (`HybridAiProviderClientTests`), và đã chạy kiểm thử nối sống `Backend :8080 ↔ CvService :8001` (xem `docs/week15/TEST_AND_PERFORMANCE_REPORT.md` mục 1.4). **Khắc phục:** Duy trì smoke test định kỳ trên staging với quota giới hạn. |
| **Các Controller CRUD phụ:** `VenueCourtController` (114 instr), `ReviewController` (108 instr), `VenueReviewController` (84 instr), `SportTypeController` (41 instr), `BookingAddonController` (35 instr), `OwnerVenuesController` (21 instr), `VenueAddonController` (28.2%) | **0.0% – 28.2%** | Các luồng nghiệp vụ trọng yếu và bảo mật đã được kiểm qua `AuthApiTests`, `SecurityAuditApiTests`, `ErrorResponseApiTests`, `AddonApiTests` và `Frontend` contract tests; chưa tách `@WebMvcTest` riêng cho từng controller CRUD phụ. | **Trung bình** (edge-case tham số phân trang, validation phụ) | **Hiện tại:** Toàn bộ 41 frontend operations đã được kiểm hợp đồng qua `Frontend/tests/frontend.test.js` và `npm run contract:check`. **Khắc phục:** Bổ sung `@WebMvcTest` cho các nhánh biên (pagination âm/vượt giới hạn, xóa tài nguyên có ràng buộc FK). |
| **Tiện ích CLI & Bootstrap:** `AccountProvisioning` (99 instr), `RentalPhotoMigration` (38 instr), `BackendApplication` (3.4%), `EquipmentAssetState` (0.0%) | **0.0% – 3.4%** | Là các công cụ CLI chạy thủ công (`--provision-auth-account`, `--migrate-rental-photos`) và hàm `main()`. | **Thấp** (không nằm trên luồng HTTP request của người dùng cuối) | **Hiện tại:** Chỉ kích hoạt thủ công bởi quản trị viên khi vận hành. **Khắc phục:** Viết unit test mock `Environment`/`UserRepository` cho `AccountProvisioning` và `RentalPhotoMigration`. |
| **Các nhánh exception ít gặp trong `error` & `service`** (`error`: 39.29% branch; `service`: 22.22% branch) | **22.22% – 39.29% branch** | Một số nhánh xử lý lỗi hiếm gặp (lỗi I/O cục bộ, lỗi parse đặc biệt, lỗi kết nối bất thường) chưa có test case riêng. | **Thấp – Trung bình** | **Hiện tại:** `GlobalExceptionHandler` đảm bảo mọi lỗi không lường trước đều trả về chuẩn RFC 9457 (`application/problem+json`) và không rò rỉ stack trace. |

---

## 4. Lệnh tái hiện (Reproducible Commands)

Tất cả lệnh chạy từ thư mục gốc của repository (`HK1_2627_INT3505E_2_Group4`) trên Windows PowerShell:

### 4.1. Backend Offline Test Suite + JaCoCo Report
```powershell
cd Backend
.\mvnw.cmd -B test jacoco:report "-Dtest=!BookingMysqlTests,!BackendApplicationTests"
```
- **Báo cáo Surefire XML:** `Backend/target/surefire-reports/TEST-*.xml`
- **Báo cáo JaCoCo HTML / XML:** `Backend/target/site/jacoco/index.html` và `Backend/target/site/jacoco/jacoco.xml`

*(Tùy chọn — khi có MySQL local với schema `booking_test_local` để chạy suite tích hợp thật):*
```powershell
$env:BOOKING_TEST_MYSQL_URL="jdbc:mysql://127.0.0.1:3306/booking_test_local"
$env:BOOKING_TEST_MYSQL_USER="<user>"
$env:BOOKING_TEST_MYSQL_PASSWORD="<password>"
.\mvnw.cmd -B test "-Dtest=BookingMysqlTests,BackendApplicationTests"
```

### 4.2. CvService Test Suite (`pytest`)
```powershell
cd CvService
.\.venv\Scripts\python.exe -m pytest -v
```

### 4.3. Frontend Unit/Adapter Tests & OpenAPI Contract Check
```powershell
cd Frontend
npm test
npm run contract:check
```
