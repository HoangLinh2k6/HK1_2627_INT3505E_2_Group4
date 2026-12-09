# Đặt Sân — Frontend đặt sân online

Frontend **JavaScript / React / Vite** cho đồ án Kiến trúc hướng dịch vụ, đã tích hợp trực tiếp với **Backend Spring Boot + MySQL** theo mô hình `users → venues → courts → bookings`, cùng `sport_types`, `payments`, `reviews`, dịch vụ bổ sung/thuê dụng cụ (Cloudinary) và **3 tính năng AI** (tìm sân bằng giọng nói, tóm tắt đánh giá, đánh giá hư hại dụng cụ).

## Chạy frontend

Cần Node.js **22.12+** và npm. Mở terminal tại thư mục `Frontend/`:

```powershell
cd Frontend
npm install
npm run dev
```

Mở <http://127.0.0.1:5173>. `Ctrl+C` để dừng.

### Chế độ kết nối API (`http` mặc định vs `mock` dự phòng)

- **Mặc định (`VITE_API_MODE=http`):** `api/client.js` gọi trực tiếp Backend thật qua `/api/v1` (Vite proxy chuyển tiếp tới `http://127.0.0.1:8080`, giữ nguyên cookie refresh `HttpOnly` với `credentials: include`). Copy [apps/web/.env.example](apps/web/.env.example) thành `apps/web/.env.local` để đổi `API_PROXY_TARGET` nếu cần.
- **Chế độ dự phòng offline (`VITE_API_MODE=mock`):** Đặt `VITE_API_MODE=mock` trong `apps/web/.env.local` để chạy bằng dữ liệu mô phỏng trong bộ nhớ tab khi không có Backend. Chi tiết xem [MOCK_SCOPE.md](docs/MOCK_SCOPE.md).

Tài khoản mẫu khi chạy chế độ `mock`:

| Tài khoản demo       | Vai trò                      | Mật khẩu     |
| -------------------- | ---------------------------- | ------------ |
| `player@keosan.demo` | CUSTOMER — người đặt sân     | `Demo@12345` |
| `owner@keosan.demo`  | OWNER — chủ sân              | `Demo@12345` |
| `admin@keosan.demo`  | ADMIN — quản lý môn thể thao | `Demo@12345` |

## Các màn hình & luồng nghiệp vụ đã tích hợp

- Tìm cơ sở theo từ khóa, thành phố, quận/huyện, môn thể thao, số người, giá; sắp xếp, phân trang và **tìm kiếm bằng giọng nói (AI Voice Search)**.
- Chi tiết cơ sở gồm nhiều sân riêng biệt, tiện ích, đánh giá và **tóm tắt đánh giá bằng AI (AI Review Summary)**.
- Chi tiết sân: lịch trống theo ngày, thời lượng 30–180 phút, báo giá trước khi gửi yêu cầu.
- Đăng ký, đăng nhập, tự động refresh phiên khi `401`, đăng xuất và sửa hồ sơ cá nhân.
- Lịch đặt của tôi; chi tiết yêu cầu, trạng thái giữ chỗ, xác nhận, check-in/check-out, hoàn thành, hủy.
- Dịch vụ bổ sung & thuê dụng cụ: đặt add-on, giao nhận, tải ảnh trước/sau thuê lên Cloudinary và **đánh giá hư hại dụng cụ bằng AI (AI Damage Assessment)**.
- Thanh toán (`CASH`/`VNPAY`), lịch sử thanh toán, xác nhận/hủy lượt thanh toán.
- Viết/sửa/xóa đánh giá gắn với lịch đã hoàn thành.
- Chủ sân quản lý cơ sở, các sân bên trong, dịch vụ/tài sản, danh sách lịch và thao tác xác nhận/hoàn thành/hủy.
- Admin quản lý danh mục môn thể thao.

## Contract & Cấu trúc chính

- Contract frontend: [frontend-openapi.yaml](packages/contracts/frontend-openapi.yaml) (**42 operations**: 41 operations frontend + 1 callback dự phòng), đồng bộ với Backend OpenAPI tại [Backend/src/main/resources/static/openapi.yaml](../Backend/src/main/resources/static/openapi.yaml).
- Tài liệu tích hợp: [FRONTEND_HANDOFF.md](docs/FRONTEND_HANDOFF.md).

```text
apps/web/src/
  api/client.js, services.js, backendAdapter.js  # Kết nối HTTP Backend thật hoặc Mock
  mocks/fixtures.js, transport.js                # Dữ liệu/scenario dự phòng khi chạy mode mock
  context/AuthContext.jsx                        # Phiên đăng nhập, tự refresh JWT
  components/                                    # Form, trạng thái, phân trang, đánh giá, dịch vụ/AI
  pages/                                         # Explore, VenueDetail, CourtDetail,
                                                 # Bookings, BookingDetail, Account,
                                                 # Owner, SportsAdmin, Guide
packages/contracts/frontend-openapi.*            # Contract frontend YAML/JSON
packages/shared/time.js                          # Múi giờ, khoảng thời gian, VND
tests/*.test.js                                  # 22 automated tests (client, proxy, adapter, UI flows, AI)
docs/FRONTEND_HANDOFF.md                         # Quy ước tích hợp
docs/MOCK_SCOPE.md                               # Phạm vi mock dự phòng
docs/FRONTEND_VERIFICATION.md                    # Bằng chứng kiểm tra giao diện
```

## Kiểm tra

```powershell
npm run contract:check  # Kiểm tra contract hiện tại và bản xuất YAML/JSON (42 operations)
npm test                # Chạy 22 automated tests (client, proxy, backendAdapter, UI flows, AI)
npm run check           # Contract + toàn bộ 22 tests + production Vite build
```
