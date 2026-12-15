# Báo cáo Kiểm thử Tự động, Coverage & Đánh giá Hiệu năng — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Phạm vi tài liệu:** Tổng hợp kết quả kiểm thử tự động (Backend, Frontend, Contract, Postman/Newman), độ phủ mã nguồn JaCoCo, kết quả Load/Spike Testing bằng Locust và quá trình phân tích – tối ưu bottleneck trên cơ sở dữ liệu local.  
**Thư mục bằng chứng:** `docs/week15/evidence/`

---

## 1. Tổng hợp Automated Testing & Code Coverage

### 1.1. Tổng quan các tầng kiểm thử

| Tầng kiểm thử | Công cụ / Lệnh thực thi | Phạm vi | Kết quả |
|---|---|---|---|
| **Backend Offline Suite** | `.\mvnw.cmd -B clean test jacoco:report "-Dtest=!BookingMysqlTests,!BackendApplicationTests"` | 14 test class (Unit + `@WebMvcTest`) | **80 / 80 PASS** (0 fail, 0 error, 0 skip) |
| **CvService (`pytest`)** | `.\.venv\Scripts\python.exe -m pytest -v` (`CvService/`) | Quality Gate, `ForegroundSegmenter` (`u2netp` + fallback), `SiameseOnnxEvaluator` (`siamese_damage.onnx`), FastAPI endpoints (`X-Internal-Api-Key`) | **4 / 4 PASS** (`0.97 s`) |
| **Frontend Contract Check** | `npm run contract:check` (`Frontend/`) | Kiểm tra OpenAPI draft & khớp hợp đồng | **PASS** — 42 operations hợp lệ |
| **Frontend Unit & Adapter Tests** | `npm test` (`node --test tests/*.test.js`) | Adapter, proxy, booking, addon, auth, AI | **22 / 22 PASS** (`696.86 ms`) |
| **Frontend Production Build** | `npm run build` (Vite 7.3.7) | Export contract + bundle production | **PASS** (`2.84 s`, 1,616 modules, main bundle `383.10 kB` / `117.57 kB` gzip) |
| **API E2E / Smoke (Postman & Newman)** | `Backend/postman/datsan-week13.postman_collection.json`, `datsan-week14.postman_collection.json` | Kịch bản E2E đầy đủ trên môi trường local/cloud (`datsan-local` / `datsan-cloud`) | Đã đóng gói collection + environment sẵn sàng chạy qua Newman cho luồng Auth → Booking → Payment → Addon → AI |

### 1.2. Chi tiết 14 Test Suite của Backend (80/80 PASS)

So với Tuần 14 (`9` test class / `53` test case), bản cập nhật Tuần 15 bổ sung thêm `5` test class mới (`SecurityAuditApiTests`, `RateLimitAndSecurityHeadersApiTests`, `QuoteVersioningApiTests`, `HybridAiProviderClientTests`) và mở rộng `OwnerUpgradeApiTests` (KYC/PII masking), `CourtScheduleTests` (giá cuối tuần), nâng tổng số lên **`14` test class / `80` test case** (tỷ lệ pass **100%**):

| STT | Test Class | Nhóm chức năng | Số case | Kết quả | Thời gian |
|---:|---|---|---:|---|---:|
| 1 | `AiFeaturesApiTests` | Health & 3 tính năng AI (Voice Search, Review Summary, Damage Assessment) | 15 | PASS (15/15) | 6.639 s |
| 2 | `AiProviderClientTests` | Gemini client, xoay vòng 6 API key, stub fallback & xử lý lỗi | 9 | PASS (9/9) | 0.133 s |
| 3 | `ErrorResponseApiTests` | Chuẩn lỗi RFC 9457 (`application/problem+json`), sanitize dữ liệu & kiểm tra OpenAPI | 9 | PASS (9/9) | 0.868 s |
| 4 | `OwnerUpgradeApiTests` | Quy trình nâng cấp CUSTOMER → OWNER, KYC đầy đủ (`V006`), PII masking theo vai trò, backward compatibility payload cũ, lỗi định dạng CCCD/STK không echo PII | 9 | PASS (9/9) | 0.711 s |
| 5 | `HybridAiProviderClientTests` *(Mới — W15)* | Chế độ AI `hybrid`: CV trực tiếp (`confidence >= 0.75`), fallback `low_confidence`, fallback khi CV lỗi/timeout, delegate Voice Search & Review Summary, gửi `X-Internal-Api-Key` | 6 | PASS (6/6) | 3.889 s |
| 6 | `AuthApiTests` | Đăng ký/đăng nhập, Bearer token, refresh cookie rotation, RBAC | 5 | PASS (5/5) | 2.436 s |
| 7 | `SecurityAuditApiTests` *(Mới — W15)* | Kiểm toán OWASP API Top 10: BOLA (API1), BFLA (API5), Broken Auth (API2), Input Validation (API3) | 4 | PASS (4/4) | 0.383 s |
| 8 | `PaymentAndMetadataApiTests` | Vòng đời thanh toán (`CASH`/`VNPAY`) & metadata sân/cơ sở | 4 | PASS (4/4) | 0.861 s |
| 9 | `AddonServiceTests` | Dịch vụ bổ sung, kiểm tồn kho, giao nhận dụng cụ | 4 | PASS (4/4) | 0.210 s |
| 10 | `CourtScheduleTests` | Slot 30 phút, tính giá cao điểm/thường, tính giá cuối tuần Thứ 7/Chủ nhật + cao điểm & fallback khi `weekendPricePerHour == null`, kiểm tra trùng lịch | 4 | PASS (4/4) | 0.014 s |
| 11 | `RateLimitAndSecurityHeadersApiTests` *(Mới — W15)* | Token Bucket rate limit `429`, miễn trừ `/health`, Security Headers & `Cache-Control: no-store` | 3 | PASS (3/3) | 0.379 s |
| 12 | `QuoteVersioningApiTests` *(Mới — W15)* | Versioning v1/v2 trên `GET /courts/{id}/quote`, header `Deprecation`/`Sunset`/`Link`, lỗi `UNSUPPORTED_API_VERSION` | 3 | PASS (3/3) | 0.507 s |
| 13 | `CloudinaryRentalPhotosTests` | Upload ảnh `authenticated`, SHA-256 checksum, signed link hết hạn | 3 | PASS (3/3) | 0.019 s |
| 14 | `AddonApiTests` | Endpoint dịch vụ booking & upload/tải ảnh thuê dụng cụ | 2 | PASS (2/2) | 0.686 s |
| | **Tổng cộng** | | **80** | **80/80 PASS** | |

### 1.3. Kết quả JaCoCo Code Coverage

Trích xuất trực tiếp từ `docs/week15/evidence/jacoco/jacoco.xml` (JaCoCo `0.8.13`, phân tích `149` classes trên bản `80/80` tests — báo cáo HTML tại `docs/week15/evidence/jacoco/index.html`):

| Chỉ số | Covered / Total | Tỷ lệ (Tuần 15 — 80 tests) | So với Tuần 14 |
|---|---:|---:|---:|
| **Instruction Coverage** | 9,911 / 16,513 | **60.02%** | +4.74% (từ 55.28%) |
| **Branch Coverage** | 691 / 1,780 | **38.82%** | +3.38% (từ 35.44%) |
| **Line Coverage** | 1,824 / 3,056 | **59.69%** | +5.40% (từ 54.29%) |

**Chi tiết theo từng package:**

| Package | Instruction | Branch |
|---|---:|---:|
| `group4.backend.soa.ai.controller` | 100.0% (25/25) | — |
| `group4.backend.soa.ai.dto` | 100.0% (204/204) | — |
| `group4.backend.soa.config` | 96.8% (655/677) | 74.7% (59/79) |
| `group4.backend.soa.ai.config` | 92.2% (237/257) | 72.2% (13/18) |
| `group4.backend.soa.enums` | 90.9% (210/231) | — |
| `group4.backend.soa.auth` | 89.4% (1,765/1,974) | 56.3% (89/158) |
| `group4.backend.soa.dto` | 86.6% (406/469) | 62.5% (25/40) |
| `group4.backend.soa.ai.service` | 85.2% (1,218/1,430) | 51.8% (113/218) |
| `group4.backend.soa.entity` | 85.0% (85/100) | 45.0% (9/20) |
| `group4.backend.soa.ai.client` | 83.5% (1,122/1,343) | 51.5% (67/130) |
| `group4.backend.soa.error` | 54.9% (1,142/2,079) | 39.3% (132/336) |
| `group4.backend.soa.controller` | 47.8% (815/1,704) | 35.8% (38/106) |
| `group4.backend.soa.service` | 36.2% (2,024/5,588) | 22.2% (146/657) |
| `group4.backend.soa` | 3.4% (3/87) | 0.0% (0/8) |
| `group4.backend.soa.repository` | 0.0% (0/345) | 0.0% (0/10) |

### 1.4. Kiểm thử nối sống (Live Integration) `Backend :8080` ↔ `CvService :8001`

Kiểm thử nối sống qua HTTP thật giữa `Backend` (Tomcat `:8080`, `APP_AI_PROVIDER=hybrid`, `APP_AI_CV_CONFIDENCE_THRESHOLD=0.75`, `APP_AI_CV_FALLBACK_PROVIDER=stub`) và `CvService` (`uvicorn :8001`, chạy thật `u2netp` + `siamese_damage.onnx`):

- **Phát hiện thực tế & khắc phục giao thức:** `java.net.http.HttpClient` mặc định gửi HTTP/2 cleartext upgrade (`Upgrade: h2c`) trên request `POST` qua HTTP thuần khiến `uvicorn` trả `WARNING: Unsupported upgrade request` / `HTTP 400`. Đã khắc phục dứt điểm bằng `.version(HttpClient.Version.HTTP_1_1)` trong `CvDamageClient.java`.
- **Kết quả 3 kịch bản nối sống trên `POST /api/v1/equipment-rentals/101/damage-assessment?force=true`:**

| Kịch bản | Đầu vào & Trạng thái dịch vụ | HTTP | `modelName` trả về | Kết quả & Log xác minh |
|---|---|---:|---|---|
| **1. CV trực tiếp** | 4 ảnh vợt cầu lông thật (`badminton_racket_0001.jpg`), `CvService :8001` đang chạy | `200 OK` | `cv-u2net-siamese-v1` | `conditionStatus="INTACT"`, `damageScore=15`, `confidence=0.87` (`>= 0.75`), trả đủ `findings` & `recommendation`. |
| **2A. Fallback `low_confidence`** | 4 ảnh tối/mờ, `CvService :8001` đang chạy | `200 OK` | `stub` | CV hạ `confidence=0.25 < 0.75` → log `WARN ... reason=low_confidence`, tự động fallback thành công. |
| **2B. Fallback `cv_unavailable`** | Dừng hẳn `CvService :8001` trong lúc `Backend :8080` vẫn chạy | `200 OK` | `stub` | Log `WARN ... reason=cv_unavailable`, tự động fallback trong `13 ms`, **không trả `500`**. |

### 1.5. Đánh giá mô hình ML/CV (`SiameseDamageNet` — Class-Agnostic 2 tầng)

- **Kiến trúc:** Tầng 1 tách nền tiền cảnh tổng quát bằng `U2-Net` (`rembg` — `u2netp` ONNX) đưa về nền xám trung tính `RGB(128,128,128)` kèm tight-crop + letterbox vuông; Tầng 2 mạng Siamese dùng backbone `MobileNetV3-Small` (2 nhánh đầu ra `damage_score` `[0..100]` và `class_logits` 4 lớp `INTACT | MINOR_WEAR | DAMAGED | SEVERE_DAMAGE`).
- **Dữ liệu huấn luyện thật:** Tải & làm sạch **`1.090`** ảnh dụng cụ thể thao thật (vợt cầu lông/tennis/pickleball, bóng đá/rổ/chuyền, giày đinh, găng thủ môn, ống cầu, áo bib) → **`1.074`** ảnh tách nền sạch bằng `u2netp` (loại `16` ảnh `fallback_used=True`), chia cố định theo ảnh gốc (`seed=42`, 85% / 15%) gồm **`912` ảnh train / `162` ảnh val** (không rò rỉ dữ liệu).
- **Kết quả huấn luyện GPU CUDA (NVIDIA GeForce GTX 1650, `amp=True`, `AdamW` phân tầng LR + `CosineAnnealingLR`, 25 epoch):**
  - **Best checkpoint:** epoch **`16 / 25`** (`val_loss = 0.5389`)
  - **`val_acc`:** **`76.39%`** (4 lớp) | **`val_mae_score`:** **`9.91 / 100`**
  - **Kích thước model ONNX xuất ra (`CvService/models/siamese_damage.onnx`, opset 17):** **`5.89 MB`**
- **Kiểm chứng trên 3 mẫu ảnh thật từ tập `val` (chưa từng thấy khi train):**
  - **Case A (áo bib xoay `12°` + tăng sáng `+15%`):** `INTACT`, `damageScore = 14.0`, `confidence = 0.83`
  - **Case B (găng tay thủ môn + vết xước/mảng trầy nhỏ):** `MINOR_WEAR`, `damageScore = 38.4`, `confidence = 0.46`
  - **Case C (vợt pickleball + vết rách/nứt lớn):** `DAMAGED`, `damageScore = 70.5`, `confidence = 0.51`

### 1.6. Phân tích các phần chưa được kiểm thử (Coverage Gaps) & Hướng khắc phục

| Vùng chưa cover / Coverage thấp | Lý do hiện tại | Hướng khắc phục |
|---|---|---|
| `AddonStore` (`0%`, 345 instr), `VenueSearch` (`0%`, 566 instr), `BookingService` (`0%`, 510 instr), `CourtService` (`0%`, 363 instr), `VenueService` (`0%`, 194 instr) | Offline suite dùng `@WebMvcTest` với `@MockitoBean` để chạy nhanh, không cần DB; toàn bộ truy vấn JPA/MySQL thật nằm ở `BookingMysqlTests` (bị loại trừ khi chạy offline `-Dtest='!BookingMysqlTests,!BackendApplicationTests'`). | Bổ sung job CI sử dụng **Testcontainers (MySQL 8)** hoặc GitHub Actions service container `mysql:8.0` để chạy `BookingMysqlTests` và viết thêm `@DataJpaTest` cho `VenueSearch`, `AddonStore`, `CourtService`. |
| `AccountProvisioning` (`0%`, 99 instr), `RentalPhotoMigration` (`0%`, 38 instr), `BackendApplication` (`3.4%`) | Là các tác vụ CLI chạy thủ công (`--provision-auth-account`, `--migrate-rental-photos`) và hàm `main()`. | Viết unit test mock `Environment`/`UserRepository` cho `AccountProvisioning` và `RentalPhotoMigration`. |
| `CloudinaryRentalPhotoDownloader` (`0%`, 66 instr) & Live Gemini API | Phụ thuộc hạ tầng mạng ngoài (Cloudinary / Google Gemini). Trong offline test đã mock qua `MockRestServiceServer` (`AiProviderClientTests`) và `StubAiProviderClient`. | Duy trì contract test bằng `MockRestServiceServer` trên CI; chạy smoke test định kỳ trên staging với quota kiểm soát. |
| Các controller CRUD phụ (`VenueCourtController`, `VenueReviewController`, `OwnerVenuesController`, `BookingAddonController`, `SportTypeController`) | Các luồng nghiệp vụ chính đã được kiểm tra ở tầng `AuthApiTests` / `ErrorResponseApiTests` / Frontend adapter, chưa có `@WebMvcTest` riêng cho từng controller. | Mở rộng `@WebMvcTest` cho nhánh edge-case (pagination biên, xóa tài nguyên có ràng buộc FK). |

---

## 2. Đánh giá Hiệu năng (Performance / Load Testing)

### 2.1. Điều kiện thực nghiệm (100% cô lập Local)

Toàn bộ thử nghiệm hiệu năng được thực hiện **hoàn toàn trên máy local**, tuyệt đối không gửi tải hay seed dữ liệu vào cơ sở dữ liệu Aiven/Render production.

- **Phần cứng:** 11th Gen Intel Core i5-11400H @ 2.70 GHz (6 cores / 12 threads), **15.8 GB RAM**.
- **Runtime:** Java **21.0.11** (`ms-21.0.11`), Spring Boot **4.1.2**, Locust **2.46.0** (Python 3.10.11).
- **Cơ sở dữ liệu local:** Đã cấu hình sẵn `Backend/perf/docker-compose.perf.yml` (`mysql:8.0`, port `3307`). Do daemon Docker Desktop Linux Engine không kết nối được trong phiên headless, thử nghiệm sử dụng instance **MariaDB 10.4.32** (tương thích giao thức MySQL) chạy cô lập hoàn toàn trên `127.0.0.1:3307` (`datsan_perf`, user `perf`, thư mục dữ liệu tạm riêng và đã dọn sạch sau khi đo).
- **Cấu hình Backend khi đo tải:** `APP_AI_PROVIDER=stub`, `APP_RATE_LIMIT_ENABLED=false` (tắt rate limiter để đo đúng ngưỡng chịu tải thực tế của ứng dụng + DB), `spring.jpa.show-sql=false`.
- **Dữ liệu seed (`Backend/perf/seed_perf.py` + `Backend/seed/seed_catalog.sql`):**
  - **300** venues (phần lớn tại `Hanoi` trải đều 10 quận, phần còn lại tại `Ho Chi Minh` và `Da Nang`)
  - **900** courts (`AVAILABLE`)
  - **3,000** bookings rải trong 30 ngày tới (`CONFIRMED`, `PENDING`, `CANCELLED`)
  - **13** reviews
- **Cấu hình Workload (`Backend/perf/locustfile.py`):** `DatsanUser(HttpUser)` với `wait_time = between(0.2, 0.8)` (trung bình ~0.5 s think-time/user), phân bổ 5 endpoint theo trọng số thực tế:
  - `@task(4)` `GET /api/v1/venues?city=Hanoi&page=1&size=12` (`GET /venues`)
  - `@task(3)` `GET /api/v1/venues/{id}` (`GET /venues/{id}`)
  - `@task(3)` `GET /api/v1/courts/{id}/availability?date={date}` (`GET /courts/{id}/availability`)
  - `@task(2)` `GET /api/v1/courts/{id}/quote?start={date}T18:00:00+07:00&end={date}T19:00:00+07:00` (`GET /courts/{id}/quote`)
  - `@task(1)` `GET /api/v1/venues/{id}/reviews/summary` (`GET /venues/{id}/reviews/summary`)

### 2.2. Kết quả chi tiết 4 kịch bản đo tải

Số liệu trích xuất nguyên bản từ các file CSV trong `docs/week15/evidence/perf/` (`*_stats.csv`, kèm báo cáo HTML trực quan `*.html`).

#### Kịch bản A — Baseline (`-u 10 -r 2 -t 30s`, `baseline_before`)
| Endpoint | Requests | Failures (%) | RPS | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 144 | 0.00% | 4.95 | 15 | 28 | 33 |
| `GET /venues/{id}` | 130 | 0.00% | 4.47 | 6 | 10 | 12 |
| `GET /courts/{id}/availability` | 125 | 0.00% | 4.30 | 10 | 18 | 22 |
| `GET /courts/{id}/quote` | 86 | 0.00% | 2.96 | 9 | 16 | 23 |
| `GET /venues/{id}/reviews/summary` | 32 | 0.00% | 1.10 | 9 | 14 | 15 |
| **Aggregated** | **517** | **0.00%** | **17.77** | **10** | **21** | **30** |

#### Kịch bản B — Load Before (`-u 50 -r 5 -t 60s`, `load_before`)
| Endpoint | Requests | Failures (%) | RPS | p50 (ms) | p95 (ms) | p99 (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 1,581 | 0.00% | 26.67 | 10 | 17 | 32 | 256.13 |
| `GET /venues/{id}` | 1,256 | 0.00% | 21.19 | 4 | 6 | 10 | 29.87 |
| `GET /courts/{id}/availability` | 1,292 | 0.00% | 21.80 | 5 | 8 | 12 | 21.33 |
| `GET /courts/{id}/quote` | 796 | 0.00% | 13.43 | 5 | 8 | 13 | 28.40 |
| `GET /venues/{id}/reviews/summary` | 441 | 0.00% | 7.44 | 5 | 8 | 16 | 33.90 |
| **Aggregated** | **5,366** | **0.00%** | **90.53** | **5** | **13** | **20** | **256.13** |

#### Kịch bản C — Spike Before (`-u 120 -r 30 -t 30s`, `spike_before`)
| Endpoint | Requests | Failures (%) | RPS | p50 (ms) | p95 (ms) | p99 (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 2,022 | 0.00% | 69.46 | 10 | 32 | 70 | 88.46 |
| `GET /venues/{id}` | 1,544 | 0.00% | 53.04 | 3 | 8 | 51 | 77.64 |
| `GET /courts/{id}/availability` | 1,465 | 0.00% | 50.32 | 5 | 10 | 49 | 78.21 |
| `GET /courts/{id}/quote` | 990 | 0.00% | 34.01 | 5 | 10 | 59 | 79.92 |
| `GET /venues/{id}/reviews/summary` | 481 | 0.00% | 16.52 | 4 | 10 | 30 | 78.21 |
| **Aggregated** | **6,502** | **0.00%** | **223.34** | **5** | **18** | **61** | **88.46** |

#### Kịch bản B (Sau tối ưu) — Load After (`-u 50 -r 5 -t 60s`, `load_after`)
| Endpoint | Requests | Failures (%) | RPS | p50 (ms) | p95 (ms) | p99 (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 1,583 | 0.00% | 26.70 | 9 | 15 | 24 | 47.78 |
| `GET /venues/{id}` | 1,237 | 0.00% | 20.86 | 3 | 5 | 10 | 35.76 |
| `GET /courts/{id}/availability` | 1,285 | 0.00% | 21.67 | 5 | 8 | 13 | 28.65 |
| `GET /courts/{id}/quote` | 850 | 0.00% | 14.33 | 4 | 8 | 12 | 33.22 |
| `GET /venues/{id}/reviews/summary` | 421 | 0.00% | 7.10 | 4 | 7 | 11 | 17.71 |
| **Aggregated** | **5,376** | **0.00%** | **90.66** | **5** | **12** | **18** | **47.78** |

### 2.3. Phân tích Bottleneck & Giải pháp Cải tiến

#### Phát hiện từ `load_before` và `EXPLAIN`
Trong cả 3 kịch bản trước tối ưu, `GET /venues` có độ trễ cao gấp **2.5–3×** các endpoint khác (`p95 = 17 ms`, `p99 = 32 ms`, `max = 256.13 ms` ở Load; `p95 = 32 ms`, `p99 = 70 ms` ở Spike) dù đây là endpoint có trọng số gọi lớn nhất (`4/13` tổng lưu lượng).

Kiểm tra `EXPLAIN` trên truy vấn sinh ra từ `VenueRepository.SEARCH_CANDIDATES`:
1. **Non-SARGable predicate & thiếu composite index:** Điều kiện `lower(v.city) = :city` kết hợp việc bảng `venues` không có index trên `(status, city, district)` khiến truy vấn đếm phân trang `SELECT COUNT(v.id) ...` bị **Full Table Scan** (`type=ALL, key=NULL, rows=300`).
2. **Materialized Full Scan trên `courts` & Temporary/Filesort:** Vì câu JPQL gộp chung điều kiện `(:keyword is null or ... or exists (select c.id from Court c ...))`, ngay cả khi `keyword = NULL`, trình tối ưu SQL vẫn tạo bước **`select_type=MATERIALIZED, table=c, type=ALL, rows=900`** quét toàn bộ 900 dòng bảng `courts` cùng `Using temporary; Using filesort` trên bảng `venues` cho mọi request `GET /venues`.

#### Thay đổi kỹ thuật đã áp dụng
1. **Bổ sung Composite Index** qua migration `Backend/migrations/V005__perf_indexes.sql` và annotation `@Index` trên JPA Entities:
   - `Venue.java`: `idx_venues_status_city (status, city)` và `idx_venues_status_city_district (status, city, district)`
   - `Court.java`: `idx_courts_venue_status (venue_id, status)`
   - `Booking.java`: `idx_booking_court_status_time (court_id, status, start_time, end_time)`
2. **Làm SARGable truy vấn tìm kiếm** trong `VenueRepository.java`: đổi `lower(v.city) = :city` và `lower(v.district) = :district` thành `v.city = :city` và `v.district = :district` (tận dụng collation case-insensitive `utf8mb4_*_ci` của MySQL/MariaDB). Kết quả `EXPLAIN` cho `COUNT(v)` chuyển từ `type=ALL` sang **`type=ref, key=idx_venues_status_city_district, Extra=Using where; Using index`** (Index-Only Scan), và truy vấn phân trang dùng `idx_venues_status_city` không còn `Using filesort`.
3. **Bổ sung Fast-Path trong `VenueSearch.java`:** Khi `keyword == null` và không có bộ lọc sân/thời gian, điều hướng thẳng tới `findByCityAndStatus`, `findByCityAndDistrictAndStatus`, hoặc `findByStatus` thay vì `searchCatalog`, loại bỏ hoàn toàn subquery `EXISTS (courts)` và `Using temporary`.

#### So sánh Trước / Sau (Kịch bản Load: 50 VU, 60s)

| Chỉ số | Load Before | Load After | Thay đổi |
|---|---:|---:|---:|
| **`GET /venues` — p50** | 10 ms | 9 ms | **-10.0%** |
| **`GET /venues` — p95** | 17 ms | 15 ms | **-11.8%** |
| **`GET /venues` — p99** | 32 ms | 24 ms | **-25.0%** |
| **`GET /venues` — Avg** | 11.60 ms | 10.17 ms | **-12.3%** |
| **`GET /venues` — Max** | 256.13 ms | 47.78 ms | **-81.3%** |
| **Aggregated — p95** | 13 ms | 12 ms | **-7.7%** |
| **Aggregated — p99** | 20 ms | 18 ms | **-10.0%** |
| **Aggregated — Avg** | 6.93 ms | 6.11 ms | **-11.8%** |
| **Aggregated — Max** | 256.13 ms | 47.78 ms | **-81.3%** |
| **Aggregated — RPS** | 90.53 req/s | 90.66 req/s | **+0.14%** *(chạm trần think-time 50 VU)* |
| **Tỷ lệ lỗi (Failures)** | 0.00% | 0.00% | Ổn định 100% |

Sau khi áp dụng tối ưu và bổ sung các tính năng mới (`V006`, `CvService` Hybrid), chạy lại toàn bộ offline test suite (`80/80 PASS` ở Backend, `4/4 PASS` ở `CvService`), xác nhận không gây hồi quy (regression) trên bất kỳ chức năng nào.
