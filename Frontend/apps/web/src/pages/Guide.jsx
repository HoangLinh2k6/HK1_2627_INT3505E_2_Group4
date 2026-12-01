import { Link } from 'react-router-dom';
import { Search, CalendarCheck2, Goal, ArrowUpRight } from 'lucide-react';
import { API_MODE } from '../api/client';
export default function Guide() {
  return (
    <div className="container page guide-page">
      <div className="page-heading">
        <h1>Cách đặt sân</h1>
      </div>
      <div className="guide-grid">
        {[
          [
            Search,
            '01',
            'Chọn cơ sở & sân',
            'Tìm cơ sở theo khu vực và loại sân. Mở cơ sở, chọn một sân cụ thể bên trong: Sân số 1, Sân số 2… Mỗi sân có giá và lịch riêng.',
          ],
          [
            CalendarCheck2,
            '02',
            'Chọn giờ, giữ chỗ',
            'Chọn ngày và thời lượng 30–180 phút, xem báo giá rồi gửi yêu cầu. Chủ sân có tối đa 30 phút để xác nhận giữ chỗ.',
          ],
          [
            Goal,
            '03',
            'Xỏ giày, ra sân',
            'Theo dõi xác nhận trong “Lịch đặt của tôi”, chọn thanh toán và ra sân đúng giờ. Sau khi hoàn thành, chia sẻ đánh giá về cơ sở.',
          ],
        ].map(([Icon, number, title, text]) => (
          <article key={number}>
            <span className="step-number">{number}</span>
            <Icon size={32} />
            <h2>{title}</h2>
            <p>{text}</p>
          </article>
        ))}
      </div>
      <div className="guide-policy">
        <h2>Một vài điều trước khi lên kèo</h2>
        <details open>
          <summary>Giá sân được tính thế nào?</summary>
          <p>
            Giá trên thẻ cơ sở là giá thấp nhất trong các sân đang hoạt động. Mỗi sân con có giá
            riêng mỗi giờ. Khung giờ từ 17:00 đến 22:00 có phụ thu 100.000đ/giờ; giá cuối cùng được
            hiển thị khi chọn giờ.
          </p>
        </details>
        <details>
          <summary>Có thể đổi hoặc hủy lịch không?</summary>
          <p>
            Bạn có thể hủy trước giờ bắt đầu ít nhất 2 tiếng. Để đổi giờ, hủy lịch cũ rồi đặt khung
            giờ mới nếu còn trống.
          </p>
        </details>
        <details>
          <summary>Dịch vụ tại sân và thuê dụng cụ hoạt động thế nào?</summary>
          <p>
            Bạn có thể đặt giữ trước đồ uống hoặc dụng cụ thuê ngay trong chi tiết lịch đặt. Khi tới
            sân, chủ sân thực hiện check-in và đối chiếu mã thiết bị bàn giao; với đồ thuê, bạn tải
            đủ 2 ảnh lúc nhận và 2 ảnh lúc trả (Toàn cảnh + Chi tiết) trước khi check-out hoàn tất.
          </p>
        </details>
        <details>
          <summary>Hệ thống kết nối API Backend như thế nào?</summary>
          {API_MODE === 'mock' ? (
            <p>
              Ứng dụng đang chạy ở chế độ dữ liệu mô phỏng trên trình duyệt. Đặt{' '}
              <code>VITE_API_MODE=http</code> để kết nối trực tiếp tới Backend REST API{' '}
              <code>/api/v1</code>.
            </p>
          ) : (
            <p>
              Ứng dụng đang kết nối trực tiếp tới Backend REST API tại <code>/api/v1</code> (xác
              thực phiên bằng Bearer token và HttpOnly refresh cookie). Bạn có thể tra cứu đặc tả kỹ
              thuật tại{' '}
              <a href="/api/v1/swagger-ui.html" target="_blank" rel="noreferrer">
                Swagger UI
              </a>{' '}
              hoặc tải{' '}
              <a href="/api/v1/openapi.yaml" target="_blank" rel="noreferrer">
                OpenAPI YAML
              </a>
              .
            </p>
          )}
        </details>
      </div>
      <Link className="button primary" to="/">
        Tìm sân ngay <ArrowUpRight size={18} />
      </Link>
    </div>
  );
}
