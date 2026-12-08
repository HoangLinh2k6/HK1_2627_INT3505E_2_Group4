import { useEffect, useRef, useState } from 'react';
import {
  Camera,
  CheckCircle2,
  Eye,
  Package,
  Plus,
  Trash2,
  Upload,
  Sparkles,
  RefreshCw,
} from 'lucide-react';
import { addonApi, aiApi, bookingApi, rentalPhotoApi } from '../api/services';
import { useAuth } from '../context/AuthContext';
import { useResource } from '../hooks/useResource';
import { Button, ErrorBox, Field, Loading, Modal } from './ui';
import { clockTime, displayDate, money } from '../../../../packages/shared/time';

const CONDITION_META = {
  INTACT: { label: 'Nguyên vẹn', className: 'intact' },
  MINOR_WEAR: { label: 'Hao mòn nhẹ', className: 'minor_wear' },
  DAMAGED: { label: 'Có hư hại', className: 'damaged' },
  SEVERE_DAMAGE: { label: 'Hư hại nghiêm trọng', className: 'severe_damage' },
};

const SEVERITY_LABELS = {
  LOW: 'Nhẹ',
  MEDIUM: 'Trung bình',
  HIGH: 'Cao',
};

const ORDER_STATUS_LABELS = {
  RESERVED: 'Đang giữ',
  DELIVERED: 'Đã giao',
  RELEASED: 'Đã hủy',
};

const PHOTO_SLOTS = [
  { phase: 'CHECK_IN', angle: 'OVERVIEW', label: 'Nhận đồ · Toàn cảnh' },
  { phase: 'CHECK_IN', angle: 'DETAIL', label: 'Nhận đồ · Chi tiết' },
  { phase: 'CHECK_OUT', angle: 'OVERVIEW', label: 'Trả đồ · Toàn cảnh' },
  { phase: 'CHECK_OUT', angle: 'DETAIL', label: 'Trả đồ · Chi tiết' },
];

const MAX_PHOTO_BYTES = 5 * 1024 * 1024;

export default function BookingServicesSection({
  booking,
  mine,
  owner,
  onBookingChanged,
  onSummaryChange,
}) {
  const { user } = useAuth();
  const canAssessDamage = Boolean(owner || user?.role === 'ADMIN');
  const services = useResource((signal) => addonApi.bookingServices(booking.id, signal), [
    booking.id,
  ]);
  const venueCatalog = useResource(
    (signal) =>
      mine && ['pending', 'confirmed'].includes(booking.status) && booking.venueId
        ? addonApi.venueServices(booking.venueId, signal)
        : Promise.resolve(null),
    [mine, booking.status, booking.venueId],
  );

  const [serviceId, setServiceId] = useState('');
  const [quantity, setQuantity] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [notice, setNotice] = useState('');
  const [photoRefreshKey, setPhotoRefreshKey] = useState(0);
  const [deliveringOrder, setDeliveringOrder] = useState(null);
  const orderAttempt = useRef(null);

  const bs = services.data?.data;
  useEffect(() => {
    if (bs) onSummaryChange?.(bs);
  }, [bs, onSummaryChange]);

  const activeCatalog = (venueCatalog.data?.data || []).filter((s) => s.active);

  async function runAction(fn, message) {
    setBusy(true);
    setError(null);
    setNotice('');
    try {
      await fn();
      setNotice(message);
      services.reload();
      venueCatalog.reload();
      onBookingChanged?.();
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  async function submitOrder(e) {
    e.preventDefault();
    if (!serviceId) return;
    const payload = { serviceId, quantity: Number(quantity) };
    const fingerprint = JSON.stringify(payload);
    if (orderAttempt.current?.fingerprint !== fingerprint) {
      orderAttempt.current = { fingerprint, key: crypto.randomUUID() };
    }
    setBusy(true);
    setError(null);
    setNotice('');
    try {
      await addonApi.reserveOrder(booking.id, payload, orderAttempt.current.key);
      orderAttempt.current = null;
      setServiceId('');
      setQuantity(1);
      setNotice('Đã đặt giữ dịch vụ kèm lịch.');
      services.reload();
      venueCatalog.reload();
      onBookingChanged?.();
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  const canReserve =
    mine &&
    ['pending', 'confirmed'].includes(booking.status) &&
    !bs?.checkedOutAt &&
    activeCatalog.length > 0;

  return (
    <section className="surface booking-addons">
      <div className="section-heading">
        <h2>
          <Package size={20} /> Dịch vụ & nhận/trả sân
        </h2>
        <div className="button-row">
          {owner && booking.status === 'confirmed' && !bs?.checkedInAt && (
            <Button
              loading={busy}
              onClick={() =>
                runAction(() => bookingApi.checkIn(booking.id), 'Đã xác nhận check-in nhận sân.')
              }
            >
              Check-in nhận sân
            </Button>
          )}
          {(mine || owner) &&
            booking.status === 'confirmed' &&
            bs?.checkedInAt &&
            !bs?.checkedOutAt && (
              <Button
                loading={busy}
                onClick={() =>
                  runAction(
                    () => bookingApi.checkOut(booking.id),
                    'Đã check-out và hoàn tất lịch đặt.',
                  )
                }
              >
                Check-out & hoàn tất
              </Button>
            )}
        </div>
      </div>

      {services.loading ? (
        <Loading />
      ) : services.error ? (
        <ErrorBox error={services.error} retry={services.reload} />
      ) : (
        <>
          <div className="bill-breakdown">
            <div>
              <span>Tiền sân</span>
              <strong>{money(bs.courtTotal)}</strong>
            </div>
            <div>
              <span>Dịch vụ đã giao</span>
              <strong>{money(bs.deliveredServicesTotal)}</strong>
            </div>
            <div className="bill-total">
              <span>Tổng cộng</span>
              <strong>{money(bs.total)}</strong>
            </div>
          </div>

          {bs.checkedInAt && (
            <p className="info-note">
              Đã check-in lúc {clockTime(bs.checkedInAt)} ngày {displayDate(bs.checkedInAt)}
              {bs.checkedOutAt
                ? ` · Đã check-out lúc ${clockTime(bs.checkedOutAt)} ngày ${displayDate(bs.checkedOutAt)}`
                : '.'}
            </p>
          )}

          {canReserve && (
            <form className="addon-reserve-form" onSubmit={submitOrder}>
              <Field label="Đặt thêm dịch vụ tại sân">
                <select
                  required
                  value={serviceId}
                  onChange={(e) => setServiceId(e.target.value)}
                >
                  <option value="">Chọn đồ uống hoặc dụng cụ…</option>
                  {activeCatalog.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name} — {money(s.unitPrice)}
                      {s.kind === 'CONSUMABLE' && s.availableStock != null
                        ? ` (còn ${s.availableStock})`
                        : ''}
                    </option>
                  ))}
                </select>
              </Field>
              <Field label="Số lượng">
                <input
                  required
                  type="number"
                  min={1}
                  max={100}
                  value={quantity}
                  onChange={(e) => setQuantity(e.target.value)}
                />
              </Field>
              <Button type="submit" loading={busy} disabled={!serviceId}>
                <Plus size={16} /> Đặt dịch vụ
              </Button>
            </form>
          )}

          <ErrorBox error={error} />
          {notice && (
            <p className="success-notice" role="status">
              {notice}
            </p>
          )}

          {!bs.orders.length ? (
            <p className="muted">Chưa có dịch vụ nào gắn với lịch đặt này.</p>
          ) : (
            <div className="addon-orders-list">
              {bs.orders.map((ord) => (
                <article className="addon-order-card" key={ord.id}>
                  <div className="addon-order-top">
                    <div>
                      <strong>
                        {ord.itemName} × {ord.quantity}
                      </strong>
                      <small className="muted">
                        {money(ord.unitPrice)} / đơn vị · Tổng {money(ord.total)}
                      </small>
                    </div>
                    <span className={`status addon-${ord.status.toLowerCase()}`}>
                      {ORDER_STATUS_LABELS[ord.status] || ord.status}
                    </span>
                  </div>

                  {ord.rentals.length > 0 && (
                    <div className="addon-rentals">
                      <small className="muted">
                        Mã thiết bị: {ord.rentals.map((r) => r.assetCode).join(', ')}
                      </small>
                    </div>
                  )}

                  {ord.status === 'RESERVED' && (
                    <div className="button-row">
                      {owner && bs.checkedInAt && (
                        <Button
                          variant="primary"
                          loading={busy}
                          onClick={() =>
                            ord.kind === 'RENTAL'
                              ? setDeliveringOrder(ord)
                              : runAction(
                                  () => addonApi.deliverOrder(booking.id, ord.id, {}),
                                  `Đã bàn giao ${ord.itemName}.`,
                                )
                          }
                        >
                          <CheckCircle2 size={15} />
                          {ord.kind === 'RENTAL' ? 'Đối chiếu & bàn giao thiết bị' : 'Xác nhận đã giao'}
                        </Button>
                      )}
                      {(mine || owner) && (
                        <Button
                          variant="outline"
                          disabled={busy}
                          onClick={() =>
                            runAction(
                              () => addonApi.cancelOrder(booking.id, ord.id),
                              `Đã hủy món ${ord.itemName}.`,
                            )
                          }
                        >
                          <Trash2 size={15} /> Hủy món
                        </Button>
                      )}
                    </div>
                  )}

                  {ord.rentals
                    .filter((r) => r.handedOutAt != null)
                    .map((rental) => (
                      <RentalPhotosBox
                        key={`${rental.id}:${photoRefreshKey}`}
                        rental={rental}
                        mine={mine}
                        canAssessDamage={canAssessDamage}
                        bookingStatus={booking.status}
                        onChanged={() => {
                          setPhotoRefreshKey((k) => k + 1);
                          services.reload();
                        }}
                      />
                    ))}
                </article>
              ))}
            </div>
          )}
        </>
      )}
      {deliveringOrder && (
        <DeliverRentalModal
          bookingId={booking.id}
          venueId={booking.venueId}
          order={deliveringOrder}
          onClose={() => setDeliveringOrder(null)}
          onDelivered={() => {
            const itemName = deliveringOrder.itemName;
            setDeliveringOrder(null);
            setNotice(`Đã đối chiếu mã và bàn giao ${itemName}.`);
            services.reload();
            venueCatalog.reload();
            onBookingChanged?.();
          }}
        />
      )}
    </section>
  );
}

function DeliverRentalModal({ bookingId, venueId, order, onClose, onDelivered }) {
  const assets = useResource(
    (signal) =>
      venueId ? addonApi.listAssets(venueId, order.serviceId, signal) : Promise.resolve(null),
    [venueId, order.serviceId],
  );
  const [selectedIds, setSelectedIds] = useState(() => order.rentals.map((r) => String(r.assetId)));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  function toggleAsset(assetId) {
    const id = String(assetId);
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  }

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await addonApi.deliverOrder(bookingId, order.id, { assetIds: selectedIds });
      onDelivered();
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  const catalogAssets = assets.data?.data || [];
  const allocatedSet = new Set(order.rentals.map((r) => String(r.assetId)));
  const displayAssets = catalogAssets.length
    ? catalogAssets
    : order.rentals.map((r) => ({ id: r.assetId, code: r.assetCode, state: 'AVAILABLE' }));

  return (
    <Modal title={`Bàn giao thiết bị · ${order.itemName}`} onClose={onClose}>
      <form className="form-stack" onSubmit={submit}>
        <p className="muted">
          Hệ thống đã giữ chỗ <strong>{order.quantity}</strong> thiết bị:{' '}
          <strong>{order.rentals.map((r) => r.assetCode).join(', ')}</strong>. Xác nhận đúng mã
          thiết bị thực tế bàn giao cho khách tại quầy:
        </p>
        {assets.loading ? (
          <Loading />
        ) : (
          <div className="asset-list">
            {displayAssets.map((a) => {
              const checked = selectedIds.includes(String(a.id));
              const isAllocated = allocatedSet.has(String(a.id));
              return (
                <label className="asset-row asset-check-row" key={a.id}>
                  <div>
                    <strong>
                      {a.code} {isAllocated && <span className="tiny-badge">Đã giữ chỗ</span>}
                    </strong>
                    <small className="muted">Trạng thái kho: {a.state}</small>
                  </div>
                  <input
                    type="checkbox"
                    checked={checked}
                    disabled={busy || (a.state !== 'AVAILABLE' && !isAllocated)}
                    onChange={() => toggleAsset(a.id)}
                  />
                </label>
              );
            })}
          </div>
        )}
        <ErrorBox error={error} />
        <div className="button-row">
          <Button type="button" variant="outline" onClick={onClose} disabled={busy}>
            Đóng
          </Button>
          <Button type="submit" loading={busy} disabled={selectedIds.length === 0}>
            <CheckCircle2 size={16} /> Xác nhận bàn giao ({selectedIds.length}/{order.quantity})
          </Button>
        </div>
      </form>
    </Modal>
  );
}

function RentalPhotosBox({ rental, mine, canAssessDamage, bookingStatus, onChanged }) {
  const photos = useResource((signal) => rentalPhotoApi.list(rental.id, signal), [rental.id]);
  const [busySlot, setBusySlot] = useState('');
  const [error, setError] = useState(null);
  const [preview, setPreview] = useState(null);
  const [assessment, setAssessment] = useState(null);
  const [assessmentLoading, setAssessmentLoading] = useState(false);
  const [assessmentBusy, setAssessmentBusy] = useState(false);
  const [assessmentError, setAssessmentError] = useState(null);

  useEffect(() => {
    if (!canAssessDamage) return;
    const controller = new AbortController();
    setAssessmentLoading(true);
    setAssessmentError(null);
    aiApi
      .getDamageAssessment(rental.id, controller.signal)
      .then((res) => setAssessment(res.data))
      .catch((err) => {
        if (controller.signal.aborted) return;
        // 404 means this rental has not been assessed yet; do not show an error banner.
        if (err?.status === 404) {
          setAssessment(null);
        } else {
          setAssessmentError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setAssessmentLoading(false);
      });
    return () => controller.abort();
  }, [canAssessDamage, rental.id]);

  useEffect(() => {
    return () => {
      if (preview?.isBlob && preview.url) URL.revokeObjectURL(preview.url);
    };
  }, [preview]);

  function closePreview() {
    if (preview?.isBlob && preview.url) URL.revokeObjectURL(preview.url);
    setPreview(null);
  }

  const list = photos.data?.data || [];
  const checkInCount = list.filter((p) => p.phase === 'CHECK_IN').length;
  const checkOutCount = list.filter((p) => p.phase === 'CHECK_OUT').length;
  const uploadedSlotCount = PHOTO_SLOTS.filter((slot) =>
    list.some((p) => p.phase === slot.phase && p.angle === slot.angle),
  ).length;
  const hasAllFourPhotos = uploadedSlotCount === PHOTO_SLOTS.length;
  const hasCheckOut = checkOutCount > 0;
  const canUploadAny = mine && bookingStatus === 'confirmed' && !rental.returnedAt;

  async function runDamageAssessment(force = false) {
    setAssessmentBusy(true);
    setAssessmentError(null);
    try {
      const res = await aiApi.assessDamage(rental.id, { force });
      setAssessment(res.data);
    } catch (err) {
      setAssessmentError(err);
    } finally {
      setAssessmentBusy(false);
    }
  }

  async function handleUpload(phase, angle, file) {
    if (!file) return;
    if (!['image/jpeg', 'image/png'].includes(file.type)) {
      setError({ message: 'Chỉ chấp nhận ảnh JPEG hoặc PNG.' });
      return;
    }
    if (file.size > MAX_PHOTO_BYTES) {
      setError({ message: 'Ảnh vượt quá giới hạn 5 MB.' });
      return;
    }
    const slotKey = `${phase}:${angle}`;
    setBusySlot(slotKey);
    setError(null);
    try {
      await rentalPhotoApi.upload(rental.id, { phase, angle, file });
      photos.reload();
      onChanged?.();
    } catch (err) {
      setError(err);
    } finally {
      setBusySlot('');
    }
  }

  async function viewPhoto(photo, label) {
    setError(null);
    try {
      const res = await rentalPhotoApi.link(rental.id, photo.id);
      setPreview({ url: res.data.url, expiresAt: res.data.expiresAt, label, isBlob: false });
    } catch (err) {
      if (err?.status === 409) {
        try {
          const blob = await rentalPhotoApi.download(rental.id, photo.id);
          const url = URL.createObjectURL(blob);
          setPreview({ url, label, isBlob: true });
        } catch (dlErr) {
          setError(dlErr);
        }
      } else {
        setError(err);
      }
    }
  }

  return (
    <div className="rental-photos-box">
      <div className="rental-photos-header">
        <strong>
          <Camera size={15} /> Ảnh đối chiếu thiết bị {rental.assetCode}
        </strong>
        <small className="muted">
          {rental.returnedAt
            ? `Đã trả lúc ${clockTime(rental.returnedAt)}`
            : 'Cần đủ 2 ảnh nhận (Toàn cảnh + Chi tiết) rồi 2 ảnh trả trước khi check-out'}
        </small>
      </div>

      {photos.loading ? (
        <Loading />
      ) : photos.error ? (
        <ErrorBox error={photos.error} retry={photos.reload} />
      ) : (
        <div className="photo-grid">
          {PHOTO_SLOTS.map((slot) => {
            const found = list.find((p) => p.phase === slot.phase && p.angle === slot.angle);
            const slotKey = `${slot.phase}:${slot.angle}`;
            const locked =
              !canUploadAny ||
              (slot.phase === 'CHECK_IN' && hasCheckOut) ||
              (slot.phase === 'CHECK_OUT' && checkInCount < 2);
            return (
              <div className="photo-slot" key={slotKey}>
                <span className="photo-slot-label">{slot.label}</span>
                <small className="muted">
                  {found ? `Đã tải (${clockTime(found.uploadedAt)})` : 'Chưa có ảnh'}
                </small>
                <div className="photo-slot-actions">
                  {found && (
                    <button
                      type="button"
                      className="text-button"
                      onClick={() => viewPhoto(found, `${rental.assetCode} · ${slot.label}`)}
                    >
                      <Eye size={14} /> Xem ảnh
                    </button>
                  )}
                  {!locked && (
                    <label className="photo-upload-label">
                      <Upload size={14} />
                      <span>{busySlot === slotKey ? 'Đang tải…' : found ? 'Chụp lại' : 'Tải ảnh'}</span>
                      <input
                        type="file"
                        accept="image/jpeg,image/png"
                        disabled={Boolean(busySlot)}
                        onChange={(e) => {
                          const file = e.target.files?.[0];
                          e.target.value = '';
                          handleUpload(slot.phase, slot.angle, file);
                        }}
                      />
                    </label>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      <ErrorBox error={error} />

      {canAssessDamage && (
        <div className="ai-damage-box">
          <div className="ai-damage-head">
            <strong>
              <Sparkles size={15} aria-hidden="true" /> Đánh giá hư hại bằng AI
            </strong>
            <div className="button-row">
              {assessment ? (
                <Button
                  variant="outline"
                  loading={assessmentBusy}
                  disabled={!hasAllFourPhotos}
                  onClick={() => runDamageAssessment(true)}
                >
                  <RefreshCw size={14} aria-hidden="true" /> Phân tích lại
                </Button>
              ) : (
                <Button
                  variant="primary"
                  loading={assessmentBusy}
                  disabled={!hasAllFourPhotos || assessmentLoading}
                  onClick={() => runDamageAssessment(false)}
                >
                  <Sparkles size={14} aria-hidden="true" /> Phân tích hư hại bằng AI
                </Button>
              )}
            </div>
          </div>

          {!hasAllFourPhotos && (
            <small className="muted">
              Cần đủ 4 ảnh nhận & trả (hiện có {uploadedSlotCount}/4) để AI đối chiếu tình trạng
              thiết bị.
            </small>
          )}

          {assessmentLoading ? (
            <small className="muted">Đang kiểm tra kết quả đánh giá đã lưu…</small>
          ) : assessment ? (
            <div className="ai-damage-result">
              <div className="ai-damage-metrics">
                <span
                  className={`ai-condition ${(CONDITION_META[assessment.conditionStatus] || CONDITION_META.MINOR_WEAR).className}`}
                >
                  {(CONDITION_META[assessment.conditionStatus] || CONDITION_META.MINOR_WEAR).label}
                </span>
                <span>
                  Điểm hư hại: <strong>{assessment.damageScore}/100</strong>
                </span>
                <span>
                  Độ tin cậy: <strong>{Math.round(Number(assessment.confidence || 0) * 100)}%</strong>
                </span>
              </div>

              {assessment.findings?.length > 0 && (
                <ul className="ai-findings-list">
                  {assessment.findings.map((f, idx) => (
                    <li key={idx}>
                      <strong>{f.area}</strong>{' '}
                      <span className={`ai-severity ${String(f.severity || 'LOW').toLowerCase()}`}>
                        {SEVERITY_LABELS[f.severity] || f.severity}
                      </span>
                      : {f.description}
                    </li>
                  ))}
                </ul>
              )}

              {assessment.recommendation && (
                <p className="ai-recommendation">
                  <strong>Khuyến nghị:</strong> {assessment.recommendation}
                </p>
              )}

              <small className="muted">
                Mô hình: {assessment.modelName}
                {assessment.assessedAt
                  ? ` · Đánh giá lúc ${clockTime(assessment.assessedAt)} ngày ${displayDate(assessment.assessedAt)}`
                  : ''}
                {assessment.cached ? ' · Đã lưu' : ''}
              </small>
            </div>
          ) : (
            hasAllFourPhotos && (
              <small className="muted">
                Đã đủ 4 ảnh đối chiếu. Bấm “Phân tích hư hại bằng AI” để kiểm tra.
              </small>
            )
          )}

          <ErrorBox error={assessmentError} />
        </div>
      )}

      {preview && (
        <Modal title={preview.label} onClose={closePreview} wide>
          <img className="photo-preview-img" src={preview.url} alt={preview.label} />
          {!preview.isBlob && (
            <p className="muted">
              <a href={preview.url} target="_blank" rel="noreferrer" className="text-button">
                Mở ảnh gốc trong tab mới (link có hiệu lực 5 phút) →
              </a>
            </p>
          )}
        </Modal>
      )}
    </div>
  );
}
