# Bằng chứng Kiểm thử Hiệu năng & Tối ưu hóa (`PERFORMANCE_EVIDENCE`) — Tuần 15

**Dự án:** Đặt Sân (Kèo Sân — `HK1_2627_INT3505E_2_Group4`)  
**Phạm vi:** Tổng hợp toàn bộ số liệu thực đo tải cục bộ (Local Load / Spike Testing) bằng **Locust**, phân tích bottleneck thực tế trên truy vấn `GET /venues` cùng các tối ưu đã triển khai (`V005__perf_indexes.sql`, `VenueRepository`, `VenueSearch`).  
**Nguồn dữ liệu thô:** `docs/week15/evidence/perf/` (`baseline_before_stats.csv`, `load_before_stats.csv`, `spike_before_stats.csv`, `load_after_stats.csv` và các báo cáo HTML tương ứng).  
**Cam kết an toàn:** 100% thử nghiệm chạy trên môi trường local cô lập; **tuyệt đối không** bắn load test hay seed dữ liệu lên production (Render / Aiven).

---

## 1. Điều kiện thực nghiệm

### 1.1. Môi trường phần cứng & phần mềm
- **Hệ điều hành:** Windows (chạy cục bộ trên máy phát triển)
- **CPU / RAM:** 11th Gen Intel Core i5-11400H @ 2.70 GHz (6 cores / 12 logical processors), **15.8 GB RAM**
- **Backend Runtime:** Java **21.0.11** (`ms-21.0.11`), Spring Boot **4.1.2**
- **Load Generator:** Locust **2.46.0** (Python **3.10.11**), script tại `Backend/perf/locustfile.py`
- **Cơ sở dữ liệu cục bộ:**
  - Repo đã cấu hình sẵn `Backend/perf/docker-compose.perf.yml` (`mysql:8.0`, port `3307`, `--max_connections=300`).
  - Trong phiên đo thực tế (khi Docker Desktop Linux Engine không kết nối được ở chế độ headless), hệ thống dùng instance **MariaDB 10.4.32** (tương thích giao thức MySQL) chạy cô lập hoàn toàn trên `127.0.0.1:3307` (`datsan_perf`, user `perf`) và đã dọn sạch sau khi đo.
- **Cấu hình Backend khi đo tải:**
  - `APP_AI_PROVIDER=stub` (cô lập hiệu năng ứng dụng & DB khỏi độ trễ mạng Gemini)
  - `APP_RATE_LIMIT_ENABLED=false` (tắt rate limiter để đo đúng năng lực chịu tải thật của Spring Boot + DB thay vì bị chặn `429`)
  - `spring.jpa.show-sql=false`

### 1.2. Tập dữ liệu thử nghiệm (`Backend/perf/seed_perf.py`)
Dữ liệu được seed từ `Backend/seed/seed_catalog.sql` kết hợp sinh dữ liệu mô phỏng quy mô lớn hơn (`random.Random(42)`):
- **300 venues** (`ACTIVE`; ~72% tại `Hanoi` trải đều 10 quận, phần còn lại tại `Ho Chi Minh` và `Da Nang`)
- **900 courts** (`AVAILABLE`)
- **3,000 bookings** rải đều trong 30 ngày tới (`CONFIRMED`, `PENDING`, `CANCELLED`)
- **13 reviews**

### 1.3. Workload, Endpoints & Các kịch bản VU
Kịch bản Locust `DatsanUser(HttpUser)` dùng `wait_time = between(0.2, 0.8)` (trung bình ~0.5 s think-time/VU), phân bổ 5 endpoint đọc trọng yếu theo trọng số thực tế (`tổng trọng số = 13`):

| Trọng số | Tỷ lệ | Endpoint (Locust `name`) | Đường dẫn thực tế |
|---:|---:|---|---|
| `@task(4)` | 30.8% | `GET /venues` | `/api/v1/venues?city=Hanoi&page=1&size=12` |
| `@task(3)` | 23.1% | `GET /venues/{id}` | `/api/v1/venues/{venue_id}` |
| `@task(3)` | 23.1% | `GET /courts/{id}/availability` | `/api/v1/courts/{court_id}/availability?date={date}` |
| `@task(2)` | 15.4% | `GET /courts/{id}/quote` | `/api/v1/courts/{court_id}/quote?start={date}T18:00:00+07:00&end={date}T19:00:00+07:00` |
| `@task(1)` | 7.7% | `GET /venues/{id}/reviews/summary` | `/api/v1/venues/{venue_id}/reviews/summary` |

**4 phiên đo thực tế đã thu thập:**
1. **Baseline Before (`baseline_before`):** `10 VU`, spawn rate `2 VU/s`, thời lượng `30s`
2. **Load Before (`load_before`):** `50 VU`, spawn rate `5 VU/s`, thời lượng `60s`
3. **Spike Before (`spike_before`):** `120 VU`, spawn rate `30 VU/s`, thời lượng `30s`
4. **Load After (`load_after`):** `50 VU`, spawn rate `5 VU/s`, thời lượng `60s` *(sau khi áp dụng `V005__perf_indexes.sql` + SARGable `VenueRepository` + `VenueSearch` fast-path)*

---

## 2. Bảng kết quả thực đo

Tất cả con số dưới đây được trích nguyên bản từ cột `Request Count`, `Failure Count`, `Requests/s`, `50%`, `95%`, `99%`, `Average Response Time`, `Max Response Time` trong các file CSV thuộc `docs/week15/evidence/perf/`.

### 2.1. Tổng hợp theo 4 kịch bản (Aggregated)

| Kịch bản | VU / Spawn / Duration | Tổng Requests | Error Rate | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Avg (ms) | Max (ms) | File bằng chứng |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---|
| **Baseline Before** | 10 VU / 2/s / 30s | 517 | **0.00%** (0) | **17.77** | 10 | 21 | 30 | 11.01 | 40.47 | `baseline_before_stats.csv` |
| **Load Before** | 50 VU / 5/s / 60s | 5,366 | **0.00%** (0) | **90.53** | 5 | 13 | 20 | 6.93 | 256.13 | `load_before_stats.csv` |
| **Spike Before** | 120 VU / 30/s / 30s | 6,502 | **0.00%** (0) | **223.34** | 5 | 18 | 61 | 8.07 | 88.46 | `spike_before_stats.csv` |
| **Load After (Tối ưu)** | 50 VU / 5/s / 60s | 5,376 | **0.00%** (0) | **90.66** | 5 | 12 | 18 | 6.11 | 47.78 | `load_after_stats.csv` |

### 2.2. Chi tiết theo từng Endpoint

#### A. Baseline Before (`10 VU`, `30s` — `baseline_before_stats.csv`)
| Endpoint | Requests | Error Rate | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Avg (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 144 | 0.00% | 4.95 | 15 | 28 | 33 | 16.44 | 40.47 |
| `GET /venues/{id}` | 130 | 0.00% | 4.47 | 6 | 10 | 12 | 6.55 | 33.18 |
| `GET /courts/{id}/availability` | 125 | 0.00% | 4.30 | 10 | 18 | 22 | 10.81 | 26.58 |
| `GET /courts/{id}/quote` | 86 | 0.00% | 2.96 | 9 | 16 | 23 | 9.74 | 22.89 |
| `GET /venues/{id}/reviews/summary` | 32 | 0.00% | 1.10 | 9 | 14 | 15 | 8.81 | 15.06 |
| **Aggregated** | **517** | **0.00%** | **17.77** | **10** | **21** | **30** | **11.01** | **40.47** |

#### B. Load Before (`50 VU`, `60s` — `load_before_stats.csv`)
| Endpoint | Requests | Error Rate | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Avg (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 1,581 | 0.00% | 26.67 | 10 | 17 | 32 | 11.60 | 256.13 |
| `GET /venues/{id}` | 1,256 | 0.00% | 21.19 | 4 | 6 | 10 | 3.92 | 29.87 |
| `GET /courts/{id}/availability` | 1,292 | 0.00% | 21.80 | 5 | 8 | 12 | 5.62 | 21.33 |
| `GET /courts/{id}/quote` | 796 | 0.00% | 13.43 | 5 | 8 | 13 | 5.50 | 28.40 |
| `GET /venues/{id}/reviews/summary` | 441 | 0.00% | 7.44 | 5 | 8 | 16 | 5.13 | 33.90 |
| **Aggregated** | **5,366** | **0.00%** | **90.53** | **5** | **13** | **20** | **6.93** | **256.13** |

#### C. Spike Before (`120 VU`, `30s` — `spike_before_stats.csv`)
| Endpoint | Requests | Error Rate | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Avg (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 2,022 | 0.00% | 69.46 | 10 | 32 | 70 | 13.72 | 88.46 |
| `GET /venues/{id}` | 1,544 | 0.00% | 53.04 | 3 | 8 | 51 | 4.70 | 77.64 |
| `GET /courts/{id}/availability` | 1,465 | 0.00% | 50.32 | 5 | 10 | 49 | 5.99 | 78.21 |
| `GET /courts/{id}/quote` | 990 | 0.00% | 34.01 | 5 | 10 | 59 | 6.13 | 79.92 |
| `GET /venues/{id}/reviews/summary` | 481 | 0.00% | 16.52 | 4 | 10 | 30 | 5.41 | 78.21 |
| **Aggregated** | **6,502** | **0.00%** | **223.34** | **5** | **18** | **61** | **8.07** | **88.46** |

#### D. Load After (`50 VU`, `60s` — `load_after_stats.csv`)
| Endpoint | Requests | Error Rate | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Avg (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `GET /venues` | 1,583 | 0.00% | 26.70 | 9 | 15 | 24 | 10.17 | 47.78 |
| `GET /venues/{id}` | 1,237 | 0.00% | 20.86 | 3 | 5 | 10 | 3.57 | 35.76 |
| `GET /courts/{id}/availability` | 1,285 | 0.00% | 21.67 | 5 | 8 | 13 | 4.97 | 28.65 |
| `GET /courts/{id}/quote` | 850 | 0.00% | 14.33 | 4 | 8 | 12 | 4.82 | 33.22 |
| `GET /venues/{id}/reviews/summary` | 421 | 0.00% | 7.10 | 4 | 7 | 11 | 4.31 | 17.71 |
| **Aggregated** | **5,376** | **0.00%** | **90.66** | **5** | **12** | **18** | **6.11** | **47.78** |

---

## 3. Phân tích Bottleneck thực tế & Giải pháp tối ưu

### 3.1. Bottleneck phát hiện từ thực đo & `EXPLAIN`
Trong cả 3 kịch bản trước tối ưu (`baseline_before`, `load_before`, `spike_before`), **`GET /venues`** là điểm nghẽn rõ rệt nhất:
- Chiếm trọng số cao nhất (`4/13` ≈ 30.8% lưu lượng) nhưng có độ trễ cao gấp **2.5–3×** các endpoint khác (`p95 = 17 ms`, `p99 = 32 ms`, `max = 256.13 ms` ở Load 50 VU; `p95 = 32 ms`, `p99 = 70 ms` ở Spike 120 VU).
- Phân tích kế hoạch thực thi (`EXPLAIN`) truy vấn `VenueRepository.SEARCH_CANDIDATES` cho thấy 2 nguyên nhân gốc:
  1. **Predicate không SARGable & thiếu composite index:** Điều kiện cũ `lower(v.city) = :city` kết hợp bảng `venues` không có composite index trên `(status, city, district)` khiến câu đếm phân trang `SELECT COUNT(v.id)` bị **Full Table Scan** (`type=ALL, key=NULL, rows=300`).
  2. **Subquery `EXISTS (courts)` bị materialize toàn bảng ngay cả khi `keyword = NULL`:** Vì câu JPQL gộp chung `(:keyword is null or ... or exists (select c.id from Court c ...))`, bộ tối ưu SQL vẫn tạo bước **`select_type=MATERIALIZED, table=c, type=ALL, rows=900`** quét toàn bộ 900 dòng bảng `courts`, kèm **`Using temporary; Using filesort`** trên `venues` cho mọi request `GET /venues`.

### 3.2. Các thay đổi tối ưu đã triển khai trong mã nguồn
1. **Thêm 4 Composite Index** trong `Backend/migrations/V005__perf_indexes.sql` và đồng bộ `@Index` trên JPA entities (`Venue`, `Court`, `Booking`):
   - `idx_venues_status_city ON venues (status, city)`
   - `idx_venues_status_city_district ON venues (status, city, district)`
   - `idx_courts_venue_status ON courts (venue_id, status)`
   - `idx_booking_court_status_time ON bookings (court_id, status, start_time, end_time)`
2. **Làm SARGable truy vấn trong `VenueRepository.java` (dòng 26–35):**
   - Đổi `lower(v.city) = :city` và `lower(v.district) = :district` thành `v.city = :city` và `v.district = :district` (tận dụng collation case-insensitive `utf8mb4_*_ci`).
   - `EXPLAIN` của câu `COUNT(v)` chuyển từ `type=ALL` sang **`type=ref, key=idx_venues_status_city_district, Extra=Using where; Using index`** (Index-Only Scan), loại bỏ `Using filesort`.
3. **Bổ sung Fast-Path trong `VenueSearch.java` (dòng 49–60):**
   - Khi `keyword == null` và không có bộ lọc theo sân/thời gian (`time`, `sportTypeId`, `teamSize`, `maxPrice`), bỏ qua hoàn toàn `searchCatalog` (và subquery `EXISTS (courts)`), điều hướng thẳng sang các truy vấn có index:
     - `venues.findByCityAndDistrictAndStatus(...)`
     - `venues.findByCityAndStatus(...)`
     - `venues.findByStatus(...)`

### 3.3. Bảng so sánh Trước / Sau tối ưu (Cùng kịch bản Load: `50 VU`, `60s`)

| Chỉ số | Load Before (`load_before_stats.csv`) | Load After (`load_after_stats.csv`) | Mức cải thiện |
|---|---:|---:|---:|
| **`GET /venues` — p50** | 10 ms | **9 ms** | **-10.0%** |
| **`GET /venues` — p95** | 17 ms | **15 ms** | **-11.8%** |
| **`GET /venues` — p99** | 32 ms | **24 ms** | **-25.0%** |
| **`GET /venues` — Avg** | 11.60 ms | **10.17 ms** | **-12.3%** |
| **`GET /venues` — Max (tail spike)** | 256.13 ms | **47.78 ms** | **-81.3%** |
| **Aggregated — p50** | 5 ms | **5 ms** | 0.0% |
| **Aggregated — p95** | 13 ms | **12 ms** | **-7.7%** |
| **Aggregated — p99** | 20 ms | **18 ms** | **-10.0%** |
| **Aggregated — Avg** | 6.93 ms | **6.11 ms** | **-11.8%** |
| **Aggregated — Max** | 256.13 ms | **47.78 ms** | **-81.3%** |
| **Aggregated — Throughput (RPS)** | 90.53 req/s | **90.66 req/s** | **+0.14%** *(bị giới hạn bởi think-time `0.2–0.8s` của 50 VU)* |
| **Error Rate** | 0.00% | **0.00%** | Ổn định 100% |

---

## 4. Kết luận hiệu năng, giới hạn chịu tải & điểm cần lưu ý

### 4.1. Đánh giá hiệu năng đạt được
- **Độ tin cậy cao dưới tải cục bộ:** Toàn bộ **17,761 request** trên 4 kịch bản đo tải (lên tới **120 VU** và **223.34 req/s** ở Spike) đều đạt **0.00% error rate**.
- **Độ trễ thấp & cải thiện đuôi phân phối (tail latency) rõ rệt:** Sau tối ưu index + fast-path, tại 50 VU liên tục trong 60 giây, độ trễ tổng hợp đạt `p50 = 5 ms`, `p95 = 12 ms`, `p99 = 18 ms`; riêng `GET /venues` giảm **`-25.0%` ở p99** (`32 ms → 24 ms`) và giảm **`-81.3%` ở max latency** (`256.13 ms → 47.78 ms`).
- **Tác dụng thực tế khi mở rộng dữ liệu:** Trên tập seed 300 venues / 900 courts, lợi ích đã thấy rõ ở p99 và max; khi dữ liệu thực tế tăng lên hàng nghìn venues / hàng chục nghìn courts, việc loại bỏ `MATERIALIZED` full scan trên bảng `courts` và `Using temporary; Using filesort` sẽ tạo chênh lệch hiệu năng lớn hơn nhiều lần.

### 4.2. Giới hạn chịu tải hiện tại & các điểm chưa đo (Phạm vi minh bạch)
1. **Chưa đo lại `spike_after` (120 VU sau tối ưu):** Thư mục bằng chứng hiện có `baseline_before`, `load_before`, `spike_before`, và `load_after`. So sánh trước/sau hiện dựa trên cặp tương đương `load_before` vs `load_after` (50 VU / 60s).
2. **Workload chủ yếu là Read-heavy Catalog:** Kịch bản `Backend/perf/locustfile.py` tập trung vào 5 endpoint đọc có lưu lượng cao nhất (`venues`, `availability`, `quote`, `reviews/summary`), chưa bao gồm kịch bản ghi đồng thời cao (`POST /bookings` với pessimistic lock, thanh toán `VNPAY`, upload ảnh Cloudinary hoặc gọi `CvService` ONNX).
3. **Khác biệt giữa Local và Production (Render Free/Starter + Aiven):**
   - Trong môi trường production, có thêm độ trễ mạng internet giữa Render và Aiven MySQL, cold-start của container Render, giới hạn RAM/CPU của tier triển khai, và bộ giới hạn tốc độ `APP_RATE_LIMIT_ENABLED=true`.
   - Ngưỡng `223.34 req/s` là năng lực đo được trên máy local 6-core / DB loopback; khi lên production cần cấu hình connection pool HikariCP và bật Rate Limit phù hợp với tài nguyên tier thực tế.

### 4.3. Lệnh tái hiện đo tải cục bộ (Local Only)
```powershell
# 1. Khởi chạy MySQL local cô lập (port 3307)
docker compose -f Backend/perf/docker-compose.perf.yml up -d

# 2. Seed dữ liệu thử nghiệm (300 venues, 900 courts, 3000 bookings)
Backend\perf\.venv\Scripts\python.exe Backend\perf\seed_perf.py

# 3. Chạy Backend local trỏ vào DB 127.0.0.1:3307 với APP_AI_PROVIDER=stub, APP_RATE_LIMIT_ENABLED=false
# (không trỏ vào production)

# 4. Chạy Locust kịch bản Load (50 VU, 60s)
Backend\perf\.venv\Scripts\locust.exe -f Backend\perf\locustfile.py --headless --host http://127.0.0.1:8080 -u 50 -r 5 -t 60s --csv=docs/week15/evidence/perf/load_after --html=docs/week15/evidence/perf/load_after.html
```
