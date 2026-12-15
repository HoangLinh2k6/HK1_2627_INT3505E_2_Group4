import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  ArrowLeft,
  ArrowRight,
  MapPin,
  Star,
  Users,
  Goal,
  ChevronLeft,
  ChevronRight,
  Package,
} from 'lucide-react';
import Reviews from '../components/Reviews';
import { courtLabel } from '../components/domain';
import { venueApi, addonApi } from '../api/services';
import { useResource } from '../hooks/useResource';
import { useAuth } from '../context/AuthContext';
import { ErrorBox, Loading, EmptyState, Field, imageFor, amenities } from '../components/ui';
import { bookingDate, localDate, addDays, money } from '../../../../packages/shared/time';

export default function VenueDetail() {
  const { id } = useParams();
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const date = bookingDate(params.get('date')),
    from = params.get('from') || '',
    to = params.get('to') || '',
    type = params.get('teamSize') || '',
    page = Number(params.get('page')) || 1;
  const venue = useResource((signal) => venueApi.get(id, signal), [id, user?.id]);
  const pitches = useResource(
    (signal) =>
      venueApi.courts(
        id,
        { teamSize: type, sportTypeId: params.get('sportTypeId') || '', page, limit: 6 },
        signal,
      ),
    [id, type, page, params.get('sportTypeId'), user?.id],
  );
  const services = useResource((signal) => addonApi.venueServices(id, signal), [id, user?.id]);
  function change(values) {
    const next = new URLSearchParams(params);
    next.delete('page');
    for (const [key, value] of Object.entries(values))
      value ? next.set(key, value) : next.delete(key);
    setParams(next, { preventScrollReset: true });
  }
  if (venue.loading)
    return (
      <div className="container page">
        <Loading />
      </div>
    );
  if (venue.error)
    return (
      <div className="container page">
        <Link className="back-link" to="/">
          <ArrowLeft size={16} /> Danh sách cơ sở
        </Link>
        <ErrorBox error={venue.error} retry={venue.reload} />
      </div>
    );
  const data = venue.data.data;
  return (
    <div className="container page venue-page">
      <Link className="back-link" to="/">
        <ArrowLeft size={16} /> Danh sách cơ sở
      </Link>
      <div className="detail-heading">
        <div>
          <h1>{data.name}</h1>
          <p>
            <MapPin size={17} />
            {data.address}
          </p>
        </div>
        <span className="rating-large">
          <Star size={18} fill="currentColor" />
          <strong>{data.rating.toFixed(1)}</strong>
          <span>{data.reviewCount} đánh giá</span>
        </span>
      </div>
      <p className="info-note">
        Mở cửa {data.openTime}–{data.closeTime} · {data.city}
        {data.depositPercent > 0 ? ` · Đặt cọc ${data.depositPercent}%` : ''}
        {data.latitude != null && data.longitude != null && (
          <>
            {' · '}
            <a
              className="text-button"
              href={`https://www.google.com/maps?q=${data.latitude},${data.longitude}`}
              target="_blank"
              rel="noreferrer"
            >
              Xem bản đồ ({Number(data.latitude).toFixed(4)}, {Number(data.longitude).toFixed(4)})
            </a>
          </>
        )}
      </p>
      <div className="venue-overview">
        <img src={imageFor(data.imageKey)} alt={`Hình ảnh minh họa ${data.name}`} />
        <div>
          <h2>{data.courtCount} sân đang hoạt động</h2>
          <div className="venue-types">
            {data.courtTypes.map((item) => (
              <span key={`${item.sportTypeId}-${item.teamSize}`}>
                <Users size={16} />
                {item.count} sân {item.teamSize ? `${item.teamSize} người` : item.sportName}
              </span>
            ))}
          </div>
          <p className="body-copy">{data.description}</p>
          {(data.depositPercent > 0 || data.cancellationPolicy) && (
            <div className="venue-policy-box">
              <strong>
                Chính sách đặt / hủy sân
                {data.depositPercent > 0 ? ` (Đặt cọc ${data.depositPercent}%)` : ''}
              </strong>
              {data.cancellationPolicy ? (
                <p>{data.cancellationPolicy}</p>
              ) : (
                <p className="muted">Yêu cầu đặt cọc {data.depositPercent}% giá trị đơn đặt sân.</p>
              )}
            </div>
          )}
          <div className="amenities">
            {data.amenities.map((key) => (
              <span key={key}>{amenities[key]}</span>
            ))}
          </div>
        </div>
      </div>
      <section className="venue-pitches">
        <div className="section-heading">
          <div>
            <h2>Chọn sân</h2>
          </div>
          <Field label="Ngày ra sân">
            <input
              type="date"
              min={localDate()}
              max={addDays(localDate(), 30)}
              value={date}
              onChange={(event) => change({ date: event.target.value })}
            />
          </Field>
        </div>
        <div className="tabs" role="group" aria-label="Loại sân trong cơ sở">
          {[
            ['', 'Tất cả sân'],
            ...[...new Set(data.courtTypes.filter((t) => t.teamSize).map((t) => t.teamSize))].map(
              (size) => [String(size), `Sân ${size} người`],
            ),
          ].map(([value, label]) => (
            <button
              key={value}
              className={type === value ? 'active' : ''}
              aria-pressed={type === value}
              onClick={() => change({ teamSize: value, sportTypeId: '' })}
            >
              {label}
            </button>
          ))}
        </div>
        {pitches.loading ? (
          <Loading cards />
        ) : pitches.error ? (
          <ErrorBox error={pitches.error} retry={pitches.reload} />
        ) : !pitches.data.data.length ? (
          <EmptyState icon={Goal} title="Chưa có sân phù hợp">
            Chọn loại sân khác hoặc quay lại sau khi cơ sở cập nhật sân.
          </EmptyState>
        ) : (
          <>
            <div className="venue-pitch-grid">
              {pitches.data.data.map((pitch) => (
                <article className="physical-pitch-card" key={pitch.id}>
                  <div className="physical-pitch-image">
                    <img src={imageFor(pitch.imageKey)} alt={`Ảnh minh họa ${pitch.name}`} />
                    <span className="pitch-type">SÂN {courtLabel(pitch)}</span>
                  </div>
                  <div className="physical-pitch-body">
                    <h3>{pitch.name}</h3>
                    <div className="physical-pitch-price">
                      <span>Giá cơ bản / giờ</span>
                      <strong>
                        {pitch.basePricePerHour == null
                          ? 'Chưa có giá'
                          : money(pitch.basePricePerHour)}
                      </strong>
                    </div>
                    <Link
                      className="button primary"
                      to={`/san/${pitch.id}?${new URLSearchParams({
                        date,
                        ...(from ? { from } : {}),
                        ...(to ? { to } : {}),
                      })}`}
                      aria-label={`Chọn ${pitch.name} tại ${data.name}`}
                    >
                      Chọn sân & xem giờ trống <ArrowRight size={17} />
                    </Link>
                  </div>
                </article>
              ))}
            </div>
            {pitches.data.meta.totalPages > 1 && (
              <div className="pagination">
                <span>
                  Trang {page} / {pitches.data.meta.totalPages}
                </span>
                <div>
                  <button
                    className="icon-button"
                    aria-label="Trang sân trước"
                    disabled={!pitches.data.links.prev}
                    onClick={() => change({ page: String(page - 1) })}
                  >
                    <ChevronLeft size={18} />
                  </button>
                  <button
                    className="icon-button"
                    aria-label="Trang sân tiếp theo"
                    disabled={!pitches.data.links.next}
                    onClick={() => change({ page: String(page + 1) })}
                  >
                    <ChevronRight size={18} />
                  </button>
                </div>
              </div>
            )}
          </>
        )}
      </section>
      {services.data?.data?.some((s) => s.active) && (
        <section className="venue-services">
          <div className="section-heading">
            <h2>
              <Package size={20} /> Dịch vụ & thuê dụng cụ tại sân
            </h2>
          </div>
          <div className="addon-grid">
            {services.data.data
              .filter((s) => s.active)
              .map((s) => (
                <article className="surface addon-card" key={s.id}>
                  <span className="tiny-badge">
                    {s.kind === 'RENTAL' ? 'Thuê dụng cụ' : 'Đồ tiêu dùng'}
                  </span>
                  <h3>{s.name}</h3>
                  <div className="addon-card-bottom">
                    <strong>{money(s.unitPrice)}</strong>
                    <small className="muted">
                      {s.kind === 'CONSUMABLE' && s.availableStock != null
                        ? `Còn ${s.availableStock}`
                        : 'Đặt kèm lịch'}
                    </small>
                  </div>
                </article>
              ))}
          </div>
        </section>
      )}
      <Reviews venueId={id} onChanged={venue.reload} />
    </div>
  );
}
