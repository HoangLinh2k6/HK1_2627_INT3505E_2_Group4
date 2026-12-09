# Đặt Sân — Backend API

Backend **Java 21 / Spring Boot 4.1.2 / MySQL** cho hệ thống **Đặt Sân** (base path `/api/v1`, chuẩn lỗi RFC 9457 `application/problem+json`).

## Yêu cầu môi trường

- Java **21** (hoặc dùng Maven Wrapper `.\mvnw.cmd`)
- MySQL **8.x** (có sẵn database `defaultdb`)
- Tài khoản Cloudinary *(tùy chọn, cần khi dùng tính năng upload ảnh thuê dụng cụ)*

## Hướng dẫn chạy local

### 1. Clone repository

```powershell
git clone <repository-url>
cd HK1_2627_INT3505E_2_Group4/Backend
```

### 2. Cấu hình `.env`

Copy file mẫu [.env.example](.env.example) thành `.env` ngay trong thư mục `Backend/`:

```powershell
Copy-Item .env.example .env
```

Mở `Backend/.env` và điền thông tin thực tế:
- `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD` (bắt buộc)
- `APP_AUTH_SECURE_COOKIE=false` và `APP_AUTH_ALLOWED_ORIGINS=http://localhost:5173,http://127.0.0.1:5173` (bắt buộc khi chạy HTTP local cùng Vite proxy)
- `CLOUDINARY_URL` *(nếu dùng tính năng ảnh thuê dụng cụ)*
- `APP_AI_PROVIDER` (`stub` cho chạy offline/dự phòng hoặc `live` khi dùng Gemini API cùng `APP_AI_GEMINI_API_KEYS`)

> **Lưu ý bảo mật:** Không điền mật khẩu thật vào `application.properties` và không commit file `.env`. Spring Boot tự động đọc `Backend/.env` nhờ cấu hình `spring.config.import=optional:file:.env[.properties]`.

### 3. Chạy migration & seed tài khoản

- **Database mới hoàn toàn:** Hibernate (`ddl-auto=update`) sẽ tự khởi tạo toàn bộ bảng khi ứng dụng chạy lần đầu.
- **Database đã có schema cũ (managed schema):** Chạy tuần tự 4 file SQL trong [migrations/](migrations/):
  1. [V001__court_pricing_and_booking_idempotency.sql](migrations/V001__court_pricing_and_booking_idempotency.sql)
  2. [V002__venue_services_and_rentals.sql](migrations/V002__venue_services_and_rentals.sql)
  3. [V003__cloudinary_rental_photos.sql](migrations/V003__cloudinary_rental_photos.sql)
  4. [V004__catalog_booking_metadata_and_payment_lifecycle.sql](migrations/V004__catalog_booking_metadata_and_payment_lifecycle.sql)
- **Seed dữ liệu danh mục mẫu:** Nạp file [seed/seed_catalog.sql](seed/seed_catalog.sql) sau khi đã có tài khoản `OWNER`.
- **Seed tài khoản `OWNER` / `ADMIN` (hoặc reset mật khẩu):**

```powershell
$env:AUTH_ACCOUNT_EMAIL = 'owner@example.test'
$env:AUTH_ACCOUNT_NAME = 'Venue Owner'
$env:AUTH_ACCOUNT_ROLE = 'OWNER'   # OWNER | ADMIN | CUSTOMER
$pw = Read-Host 'Account password' -AsSecureString
$env:AUTH_ACCOUNT_PASSWORD = [System.Net.NetworkCredential]::new('', $pw).Password
try {
    .\mvnw.cmd spring-boot:run '-Dspring-boot.run.arguments=--provision-auth-account'
} finally {
    Remove-Item Env:AUTH_ACCOUNT_PASSWORD
    $pw.Dispose()
}
```

### 4. Khởi chạy Backend

```powershell
.\mvnw.cmd spring-boot:run
```

Server chạy mặc định tại `http://localhost:8080/api/v1` (thay đổi qua biến `PORT`).

### 5. Mở Swagger UI

- **Swagger UI:** <http://localhost:8080/api/v1/swagger-ui.html>
- **OpenAPI YAML (68 operations):** <http://localhost:8080/api/v1/openapi.yaml> (nguồn: [openapi.yaml](src/main/resources/static/openapi.yaml))

Để gọi endpoint yêu cầu xác thực trên Swagger UI:
1. Đăng ký `CUSTOMER` bằng `POST /auth/register` (hoặc dùng tài khoản đã seed ở bước 3).
2. Đăng nhập qua `POST /auth/login` và copy `data.accessToken`.
3. Bấm **Authorize**, dán token (không cần tiền tố `Bearer `).
4. Access token sống 15 phút; refresh cookie (`keosan_refresh`) sống 7 ngày và tự xoay vòng khi gọi `POST /auth/refresh`.

---

## Ghi chú vận hành & Kiểm thử

- **Chạy toàn bộ Offline Unit / WebMvc tests (53 tests, không cần MySQL/Gemini):**
  ```powershell
  .\mvnw.cmd clean test '-Dtest=!BookingMysqlTests,!BackendApplicationTests'
  ```
- **Chạy MySQL integration tests (`BookingMysqlTests`):** tạo DB trống có tiền tố `booking_test_` (VD: `booking_test_local`), sau đó chạy:
  ```powershell
  $env:BOOKING_TEST_MYSQL_URL = 'jdbc:mysql://127.0.0.1:3306/booking_test_local'
  $env:BOOKING_TEST_MYSQL_USER = 'booking_test'
  $env:BOOKING_TEST_MYSQL_PASSWORD = '<test database password>'
  .\mvnw.cmd -Dtest=BookingMysqlTests test
  ```
- **Migrate ảnh thuê dụng cụ cũ lên Cloudinary:**
  ```powershell
  .\mvnw.cmd spring-boot:run '-Dspring-boot.run.arguments=--migrate-rental-photos'
  ```
