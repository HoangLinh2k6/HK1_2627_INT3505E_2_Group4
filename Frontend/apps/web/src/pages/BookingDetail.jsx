import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  ArrowLeft,
  CalendarDays,
  Clock3,
  CreditCard,
  RefreshCw,
  Star,
} from 'lucide-react';
import { bookingApi, paymentApi } from '../api/services';
import { API_MODE } from '../api/client';
import { useResource } from '../hooks/useResource';
import { useAuth } from '../context/AuthContext';
import { Button, ErrorBox, Loading, EmptyState, Modal, Field, imageFor } from '../components/ui';
import { Status, courtLabel } from '../components/domain';
import { ReviewForm } from '../components/Reviews';
import BookingServicesSection from '../components/BookingServicesSection';
import { money, clockTime, displayDate } from '../../../../packages/shared/time';

const PAYMENT_METHOD_LABELS = {
  bank_transfer: 'Chuyển khoản',
  cash: 'Thanh toán tại sân',
  momo: 'Ví MoMo',
  vnpay: 'VNPay',
};

export default function BookingDetail() {
  const { id } = useParams(),
    { user, openLogin } = useAuth();
  return (
    <div className="container page">
      <Link className="back-link" to={user?.role === 'OWNER' ? '/chu-san' : '/lich-dat'}>
        <ArrowLeft size={16} />
        {user?.role === 'OWNER' ? 'Quản lý cơ sở' : 'Lịch đặt của tôi'}
      </Link>
      {user ? (
        <Detail key={`${id}:${user.id}`} id={id} user={user} />
      ) : (
        <EmptyState
          title="Đăng nhập để xem lịch đặt"
          action={<Button onClick={openLogin}>Đăng nhập</Button>}
        />
      )}
    </div>
  );
}
function Detail({ id, user }) {
  const booking = useResource((signal) => bookingApi.get(id, signal), [id]);
  const payments = useResource((signal) => paymentApi.list(id, signal), [id]);
  const [cancel, setCancel] = useState(false),
    [review, setReview] = useState(false),
    [selectedPaymentId, setSelectedPaymentId] = useState(null),
    [confirmingPayment, setConfirmingPayment] = useState(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(null),
    [success, setSuccess] = useState(''),
    [method, setMethod] = useState('bank_transfer'),
    [serviceSummary, setServiceSummary] = useState(null);
  const paymentAttempt = useRef(null);
  const b = booking.data?.data;
  useEffect(() => {
    if (b?.status !== 'pending') return;
    const timer = setTimeout(
      () => booking.reload(),
      Math.min(30000, Math.max(1000, Date.parse(b.expiresAt) - Date.now() + 100)),
    );
    return () => clearTimeout(timer);
  }, [b, booking.reload]);
  function reload() {
    booking.reload();
    payments.reload();
  }
  async function act(fn, message) {
    setBusy(true);
    setError(null);
    setSuccess('');
    try {
      await fn();
      setSuccess(message);
      reload();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  async function pay() {
    if (paymentAttempt.current?.method !== method)
      paymentAttempt.current = { method, key: crypto.randomUUID() };
    await act(
      () => paymentApi.create(id, method, paymentAttempt.current.key),
      'Đã tạo lượt thanh toán. Theo dõi kết quả bên dưới.',
    );
  }
  async function settle(paymentId, outcome) {
    await act(
      async () => {
        const { mockTransport } = await import('../mocks/transport.js');
        mockTransport.settlePayment(paymentId, outcome);
        paymentAttempt.current = null;
      },
      outcome === 'succeeded'
        ? 'Đã mô phỏng thanh toán thành công; không phát sinh tiền thật.'
        : 'Đã mô phỏng thất bại. Bạn có thể thử lại.',
    );
  }
  if (booking.loading) return <Loading />;
  if (booking.error) return <ErrorBox error={booking.error} retry={booking.reload} />;
  const mine = b.userId === user.id,
    owner = user.role === 'OWNER' && !mine;
  const checkedInAt = b.checkedInAt || serviceSummary?.checkedInAt || null;
  const checkedOutAt = b.checkedOutAt || serviceSummary?.checkedOutAt || null;
  const hasServiceOrders = Boolean(serviceSummary?.orders?.length);
  const totalBill = serviceSummary?.total ?? b.totalPrice;
  const paymentRows = payments.data?.data || [];
  const paidSum = paymentRows
    .filter((p) => p.status === 'succeeded')
    .reduce((sum, p) => sum + Number(p.amount || 0), 0);
  const hasPendingPayment = paymentRows.some((p) => p.status === 'pending');
  const outstanding = Math.max(0, totalBill - paidSum);
  let effectivePaymentStatus = b.paymentStatus;
  if (payments.data) {
    if (b.status === 'cancelled' && paidSum > 0) effectivePaymentStatus = 'refund_pending';
    else if (hasPendingPayment) effectivePaymentStatus = 'pending';
    else if (paidSum >= totalBill && totalBill > 0) effectivePaymentStatus = 'paid';
    else effectivePaymentStatus = 'unpaid';
  }
  const cancellable =
    ['pending', 'confirmed'].includes(b.status) &&
    !checkedInAt &&
    Date.parse(b.startTime) - Date.now() >= (owner ? 0 : 7200000);
  return (
    <>
      <div className="detail-heading">
        <div>
          <div className="eyebrow muted">LỊCH ĐẶT / {b.code}</div>
          <h1>{b.venueName}</h1>
          <p>
            {b.courtName} · {courtLabel(b)}
          </p>
        </div>
        <Status value={b.status} />
      </div>
      <div className="reservation-layout">
        <div>
          <article className="surface reservation-card">
            <img className="reservation-image" src={imageFor(b.imageKey)} alt="Ảnh sân minh họa" />
            <div className="reservation-body">
              <div className="booking-meta">
                <span>
                  <CalendarDays size={18} />
                  {displayDate(b.startTime)}
                </span>
                <span>
                  <Clock3 size={18} />
                  {clockTime(b.startTime)}–{clockTime(b.endTime)}
                </span>
              </div>
              <p>{b.address}</p>
              <dl className="detail-list">
                <div>
                  <dt>Người liên hệ</dt>
                  <dd>{b.contactName}</dd>
                </div>
                <div>
                  <dt>Điện thoại</dt>
                  <dd>{b.contactPhone}</dd>
                </div>
                <div>
                  <dt>Ghi chú</dt>
                  <dd>{b.note || 'Không có ghi chú'}</dd>
                </div>
                <div>
                  <dt>Trạng thái thanh toán</dt>
                  <dd>
                    <Status value={effectivePaymentStatus} payment />
                  </dd>
                </div>
                {checkedInAt && (
                  <div>
                    <dt>Check-in</dt>
                    <dd>
                      {clockTime(checkedInAt)} · {displayDate(checkedInAt)}
                    </dd>
                  </div>
                )}
                {checkedOutAt && (
                  <div>
                    <dt>Check-out</dt>
                    <dd>
                      {clockTime(checkedOutAt)} · {displayDate(checkedOutAt)}
                    </dd>
                  </div>
                )}
              </dl>
              {b.status === 'pending' && (
                <p className="info-note">
                  Chờ chủ sân xác nhận. Giữ chỗ đến {clockTime(b.expiresAt)} ngày{' '}
                  {displayDate(b.expiresAt)}; sau thời điểm này yêu cầu hết hạn.
                </p>
              )}
              {b.status === 'cancelled' && (
                <p className="info-note">Lý do hủy: {b.cancelReason || 'Lịch đã được hủy.'}</p>
              )}
              {b.paymentStatus === 'refund_pending' && (
                <p className="info-note">Khoản đã trả đang chờ chủ sân xử lý hoàn tiền.</p>
              )}
              <Link className="text-button" to={`/san/${b.courtId}`}>
                Xem sân và lịch trống →
              </Link>
            </div>
          </article>
          <BookingServicesSection
            booking={b}
            mine={mine}
            owner={owner}
            onBookingChanged={reload}
            onSummaryChange={setServiceSummary}
          />
          <section className="surface payment-history">
            <div className="section-heading">
              <h2>Lịch sử thanh toán</h2>
              <button className="text-button" onClick={reload}>
                <RefreshCw size={15} /> Cập nhật
              </button>
            </div>
            {payments.loading ? (
              <Loading />
            ) : payments.error ? (
              <ErrorBox error={payments.error} retry={payments.reload} />
            ) : !payments.data.data.length ? (
              <p className="muted">Chưa có lượt thanh toán nào.</p>
            ) : (
              payments.data.data.map((p) => (
                <div className="payment-row" key={p.id}>
                  <div>
                    <strong>{money(p.amount)}</strong>
                    <p>
                      {PAYMENT_METHOD_LABELS[p.method] || p.method} · {displayDate(p.createdAt)}
                    </p>
                    <small>{p.transactionRef || 'Chưa có mã giao dịch'}</small>
                  </div>
                  <div>
                    <Status value={p.status} payment />
                    <div>
                      <button
                        type="button"
                        className="text-button"
                        onClick={() => setSelectedPaymentId(p.id)}
                      >
                        Chi tiết giao dịch
                      </button>
                    </div>
                    {p.status === 'pending' && /^https?:\/\//.test(p.checkoutUrl || '') && (
                      <a
                        className="button outline"
                        href={p.checkoutUrl}
                        target="_blank"
                        rel="noreferrer"
                      >
                        Mở trang thanh toán
                      </a>
                    )}
                    {API_MODE === 'mock' && p.status === 'pending' && mine && (
                      <div className="demo-payment-actions">
                        <small>Mô phỏng · không thu tiền</small>
                        <Button
                          variant="outline"
                          loading={busy}
                          onClick={() => settle(p.id, 'succeeded')}
                        >
                          Giả lập thành công
                        </Button>
                        <button
                          className="text-button"
                          disabled={busy}
                          onClick={() => settle(p.id, 'failed')}
                        >
                          Giả lập thất bại
                        </button>
                      </div>
                    )}
                    {API_MODE !== 'mock' && p.status === 'pending' && (
                      <div className="demo-payment-actions">
                        {owner && (
                          <Button
                            variant="primary"
                            loading={busy}
                            onClick={() => setConfirmingPayment(p)}
                          >
                            Xác nhận đã thu tiền
                          </Button>
                        )}
                        {(mine || owner) && (
                          <button
                            type="button"
                            className="text-button danger-text"
                            disabled={busy}
                            onClick={() =>
                              act(
                                async () => {
                                  await paymentApi.cancel(p.id);
                                  paymentAttempt.current = null;
                                },
                                owner
                                  ? 'Đã đánh dấu lượt thanh toán không thành công.'
                                  : 'Đã hủy lượt thanh toán. Bạn có thể chọn phương thức khác.',
                              )
                            }
                          >
                            {owner ? 'Đánh dấu thất bại' : 'Hủy lượt / đổi phương thức'}
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                </div>
              ))
            )}
          </section>
        </div>
        <aside className="surface reservation-actions">
          <div className="total-row">
            <span>Tổng tiền</span>
            <strong>{money(totalBill)}</strong>
          </div>
          {paidSum > 0 && outstanding > 0 && (
            <small className="muted">
              Đã thanh toán {money(paidSum)} · Còn cần trả {money(outstanding)}
            </small>
          )}
          <Status value={effectivePaymentStatus} payment />
          {owner && b.status === 'pending' && (
            <Button
              loading={busy}
              onClick={() => act(() => bookingApi.confirm(id), 'Đã xác nhận lịch đặt.')}
            >
              Xác nhận yêu cầu
            </Button>
          )}
          {owner && b.status === 'confirmed' && (
            <>
              <Button
                loading={busy}
                disabled={Date.parse(b.endTime) > Date.now() || Boolean(checkedInAt || hasServiceOrders)}
                onClick={() => act(() => bookingApi.complete(id), 'Đã đánh dấu hoàn thành.')}
              >
                Đánh dấu hoàn thành
              </Button>
              {(checkedInAt || hasServiceOrders) ? (
                <small className="muted">
                  Lịch đã check-in hoặc có dịch vụ sẽ hoàn tất qua thao tác Check-out.
                </small>
              ) : (
                Date.parse(b.endTime) > Date.now() && (
                  <small className="muted">Có thể hoàn thành sau giờ kết thúc.</small>
                )
              )}
            </>
          )}
          {mine &&
            ['confirmed', 'completed'].includes(b.status) &&
            !hasPendingPayment &&
            outstanding > 0 && (
              <div className="form-stack">
                <Field label="Phương thức thanh toán">
                  <select value={method} onChange={(e) => setMethod(e.target.value)}>
                    <option value="bank_transfer">Chuyển khoản</option>
                    <option value="cash">Thanh toán tại sân</option>
                    {API_MODE === 'http' && <option value="momo">Ví MoMo</option>}
                    {API_MODE === 'http' && <option value="vnpay">VNPay</option>}
                  </select>
                </Field>
                <Button loading={busy} onClick={pay}>
                  <CreditCard size={17} />
                  Tạo lượt thanh toán ({money(outstanding)})
                </Button>
              </div>
            )}
          {mine && b.status === 'pending' && (
            <p className="info-note">Thanh toán sẽ mở khi chủ sân xác nhận yêu cầu.</p>
          )}
          {cancellable && (
            <Button variant="outline" disabled={busy} onClick={() => setCancel(true)}>
              Hủy lịch đặt
            </Button>
          )}
          {mine && b.status === 'completed' && (
            <Button variant="outline" onClick={() => setReview(true)}>
              <Star size={17} />
              {b.review ? 'Sửa đánh giá' : 'Viết đánh giá'}
            </Button>
          )}
          {mine && b.review && (
            <Link to={`/co-so/${b.venueId}`} className="text-button">
              Xem đánh giá tại cơ sở →
            </Link>
          )}
          <ErrorBox error={error} />
          {success && (
            <p className="success-notice" role="status">
              {success}
            </p>
          )}
        </aside>
      </div>
      {cancel && (
        <CancelModal
          booking={b}
          owner={owner}
          onClose={() => setCancel(false)}
          onSaved={() => {
            setCancel(false);
            setSuccess('Đã hủy lịch đặt.');
            setError(null);
            reload();
          }}
        />
      )}
      {review && (
        <ReviewForm
          venueId={b.venueId}
          bookingId={b.id}
          review={b.review}
          onClose={() => setReview(false)}
          onSaved={() => {
            setReview(false);
            booking.reload();
            setSuccess('Đã lưu đánh giá của bạn.');
          }}
        />
      )}
      {selectedPaymentId && (
        <PaymentDetailModal
          paymentId={selectedPaymentId}
          onClose={() => setSelectedPaymentId(null)}
        />
      )}
      {confirmingPayment && (
        <ConfirmPaymentModal
          payment={confirmingPayment}
          onClose={() => setConfirmingPayment(null)}
          onConfirmed={() => {
            setConfirmingPayment(null);
            paymentAttempt.current = null;
            setSuccess('Đã xác nhận thu tiền thành công.');
            setError(null);
            reload();
          }}
        />
      )}
    </>
  );
}
function ConfirmPaymentModal({ payment, onClose, onConfirmed }) {
  const [transactionRef, setTransactionRef] = useState(payment.transactionRef || '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await paymentApi.confirm(payment.id, transactionRef.trim() || undefined);
      onConfirmed();
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal title={`Xác nhận đã thu tiền · #${payment.id}`} onClose={onClose}>
      <form className="form-stack" onSubmit={submit}>
        <p className="muted">
          Phương thức: <strong>{PAYMENT_METHOD_LABELS[payment.method] || payment.method}</strong> ·
          Số tiền: <strong>{money(payment.amount)}</strong>
        </p>
        <Field label="Mã tham chiếu / biên nhận (tùy chọn)">
          <input
            maxLength={100}
            value={transactionRef}
            onChange={(e) => setTransactionRef(e.target.value)}
            placeholder="Để trống nếu muốn hệ thống tự sinh mã"
          />
        </Field>
        <ErrorBox error={error} />
        <div className="button-row">
          <Button type="button" variant="outline" onClick={onClose} disabled={busy}>
            Đóng
          </Button>
          <Button type="submit" loading={busy}>
            Xác nhận đã thu {money(payment.amount)}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
function PaymentDetailModal({ paymentId, onClose }) {
  const detail = useResource((signal) => paymentApi.get(paymentId, signal), [paymentId]);
  const p = detail.data?.data;
  return (
    <Modal title={`Giao dịch thanh toán #${paymentId}`} onClose={onClose}>
      {detail.loading ? (
        <Loading />
      ) : detail.error ? (
        <ErrorBox error={detail.error} retry={detail.reload} />
      ) : (
        <dl className="detail-list">
          <div>
            <dt>Mã thanh toán</dt>
            <dd>#{p.id}</dd>
          </div>
          <div>
            <dt>Mã lịch đặt</dt>
            <dd>#{p.bookingId}</dd>
          </div>
          <div>
            <dt>Số tiền</dt>
            <dd>{money(p.amount)}</dd>
          </div>
          <div>
            <dt>Phương thức</dt>
            <dd>{PAYMENT_METHOD_LABELS[p.method] || p.method}</dd>
          </div>
          <div>
            <dt>Trạng thái</dt>
            <dd>
              <Status value={p.status} payment />
            </dd>
          </div>
          <div>
            <dt>Mã tham chiếu</dt>
            <dd>{p.transactionRef || 'Chưa ghi nhận mã giao dịch'}</dd>
          </div>
          <div>
            <dt>Thời điểm thanh toán</dt>
            <dd>
              {p.paidAt ? `${clockTime(p.paidAt)} · ${displayDate(p.paidAt)}` : 'Chưa hoàn tất'}
            </dd>
          </div>
        </dl>
      )}
    </Modal>
  );
}
export function CancelModal({ booking, owner, onClose, onSaved }) {
  const [reason, setReason] = useState(''),
    [error, setError] = useState(null),
    [busy, setBusy] = useState(false);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await bookingApi.cancel(booking.id, reason);
      onSaved();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal title="Hủy lịch đặt này?" onClose={onClose}>
      <p>
        {booking.venueName} · {booking.courtName} · {displayDate(booking.startTime)}{' '}
        {clockTime(booking.startTime)}
      </p>
      <p className="muted">
        {owner
          ? 'Chủ sân được hủy trước giờ bắt đầu.'
          : 'Có thể hủy trước giờ chơi ít nhất 2 tiếng.'}
        {booking.paymentStatus === 'paid' && ' Khoản đã trả sẽ chuyển sang chờ hoàn tiền.'}
      </p>
      <form className="form-stack" onSubmit={submit}>
        <Field label="Lý do hủy">
          <textarea
            required
            minLength={3}
            maxLength={300}
            rows={3}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
          />
        </Field>
        <ErrorBox error={error} />
        <Button variant="danger" type="submit" loading={busy}>
          Xác nhận hủy
        </Button>
      </form>
    </Modal>
  );
}
