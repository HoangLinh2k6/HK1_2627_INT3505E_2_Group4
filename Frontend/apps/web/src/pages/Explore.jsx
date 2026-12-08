import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  ArrowUpRight,
  Search,
  MapPin,
  CalendarDays,
  Star,
  ChevronLeft,
  ChevronRight,
  X,
  Mic,
  Square,
  Sparkles,
  AlertTriangle,
} from 'lucide-react';
import { venueApi, sportApi, aiApi } from '../api/services';
import { useResource } from '../hooks/useResource';
import { Button, ErrorBox, Loading, EmptyState, imageFor, districts } from '../components/ui';
import { localDate, addDays, money, bookingDate } from '../../../../packages/shared/time';

const MAX_AUDIO_BYTES = 5 * 1024 * 1024;
const PRESET_PRICES = ['300000', '400000', '600000'];

function normalizeLookup(value) {
  return String(value || '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/^(quan|huyen|thi xa|tp\.?)\s+/i, '')
    .trim();
}

function matchDistrict(rawDistrict) {
  if (!rawDistrict) return '';
  const target = normalizeLookup(rawDistrict);
  const found = districts.find((d) => normalizeLookup(d) === target);
  return found || String(rawDistrict).trim();
}

function pickRecorderMime() {
  if (typeof MediaRecorder === 'undefined') return '';
  const candidates = [
    'audio/webm;codecs=opus',
    'audio/webm',
    'audio/ogg;codecs=opus',
    'audio/ogg',
    'audio/mp4',
  ];
  return candidates.find((type) => MediaRecorder.isTypeSupported?.(type)) || '';
}

function fileExtensionForMime(mime) {
  const lower = String(mime || '').toLowerCase();
  if (lower.includes('ogg')) return 'ogg';
  if (lower.includes('mp4') || lower.includes('m4a')) return 'm4a';
  if (lower.includes('wav')) return 'wav';
  if (lower.includes('mpeg') || lower.includes('mp3')) return 'mp3';
  return 'webm';
}

const TIME_OPTIONS = Array.from({ length: 35 }, (_, i) => {
  const totalMinutes = 6 * 60 + i * 30;
  const hh = String(Math.floor(totalMinutes / 60)).padStart(2, '0');
  const mm = String(totalMinutes % 60).padStart(2, '0');
  return `${hh}:${mm}`;
});

export default function Explore() {
  const [params, setParams] = useSearchParams();
  const date = bookingDate(params.get('date'));
  const from = params.get('from') || '';
  const to = params.get('to') || '';
  const onlyAvailable = params.get('available') === '1';
  const exactInterval = params.get('exact') === '1' && Boolean(from && to && to > from);
  const useAvailabilityFilter = Boolean(from || to || onlyAvailable);
  const timeParams = exactInterval
    ? {
        start: `${date}T${from}:00+07:00`,
        end: `${date}T${to}:00+07:00`,
      }
    : useAvailabilityFilter
      ? { date, ...(from ? { from } : {}), ...(to ? { to } : {}) }
      : {};
  const query = {
    keyword: params.get('keyword') || '',
    district: params.get('district') || '',
    city: params.get('city') || '',
    sportTypeId: params.get('sportTypeId') || '',
    teamSize: params.get('teamSize') || '',
    maxPrice: params.get('maxPrice') || '',
    ...timeParams,
    sort: params.get('sort') || '-rating,minPrice',
    page: params.get('page') || '1',
    limit: 6,
  };
  const resource = useResource((signal) => venueApi.list(query, signal), [params.toString()]);
  const sports = useResource((signal) => sportApi.list(signal), []);
  const [voiceState, setVoiceState] = useState('idle'); // idle | recording | processing
  const [recordSeconds, setRecordSeconds] = useState(0);
  const [voiceResult, setVoiceResult] = useState(null);
  const [voiceError, setVoiceError] = useState(null);
  const recorderRef = useRef(null);
  const streamRef = useRef(null);
  const chunksRef = useRef([]);
  const timerRef = useRef(null);

  useEffect(() => {
    return () => {
      clearInterval(timerRef.current);
      if (recorderRef.current && recorderRef.current.state !== 'inactive') {
        recorderRef.current.onstop = null;
        recorderRef.current.stop();
      }
      streamRef.current?.getTracks().forEach((track) => track.stop());
    };
  }, []);

  const hasFilters = Boolean(
    query.keyword ||
      query.district ||
      query.city ||
      query.sportTypeId ||
      query.teamSize ||
      query.maxPrice ||
      from ||
      to ||
      onlyAvailable,
  );

  function update(values) {
    const next = new URLSearchParams(params);
    next.delete('page');
    const nextValues = { ...values };
    if (nextValues.from && to && nextValues.from >= to) nextValues.to = '';
    Object.entries(nextValues).forEach(([key, value]) =>
      value ? next.set(key, value) : next.delete(key),
    );
    setParams(next, { preventScrollReset: true });
  }

  function applyVoiceFilters(data) {
    const f = data?.filters || {};
    const matchedDistrict = matchDistrict(f.district);
    const sportId = f.sportTypeId || f.sportId || '';
    const extractedDate = f.targetDate || f.date || '';
    const extractedFrom = f.startTime || f.from || '';
    const extractedMaxPrice = f.maxPricePerHour ?? f.maxPrice;
    const next = new URLSearchParams();
    next.set('date', extractedDate ? bookingDate(extractedDate) : date);
    if (matchedDistrict) next.set('district', matchedDistrict);
    if (sportId) next.set('sportTypeId', String(sportId));
    if (extractedFrom) next.set('from', extractedFrom);
    if (extractedMaxPrice != null && Number(extractedMaxPrice) > 0) {
      next.set('maxPrice', String(extractedMaxPrice));
    }
    // Only use keyword fallback when AI did not extract structured district or sport filters.
    if (!matchedDistrict && !sportId && f.q) {
      next.set('keyword', f.q);
    }
    if (params.get('sort')) next.set('sort', params.get('sort'));
    setParams(next, { preventScrollReset: true });
    setVoiceResult({
      transcript: data?.transcript || '',
      filters: {
        district: matchedDistrict || '',
        sportTypeId: sportId ? String(sportId) : '',
        date: extractedDate ? bookingDate(extractedDate) : '',
        from: extractedFrom || '',
        maxPrice:
          extractedMaxPrice != null && Number(extractedMaxPrice) > 0
            ? String(extractedMaxPrice)
            : '',
        keyword: !matchedDistrict && !sportId && f.q ? f.q : '',
      },
      warnings: Array.isArray(data?.warnings) ? data.warnings : [],
    });
    document.getElementById('pitch-results')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  async function submitVoiceAudio(audioBlob, filename) {
    if (!audioBlob || audioBlob.size === 0) {
      setVoiceError({ message: 'File âm thanh trống. Vui lòng thử ghi âm lại.' });
      return;
    }
    if (audioBlob.size > MAX_AUDIO_BYTES) {
      setVoiceError({ message: 'File âm thanh vượt quá giới hạn 5 MB.' });
      return;
    }
    setVoiceState('processing');
    setVoiceError(null);
    try {
      const res = await aiApi.voiceSearch(audioBlob, filename);
      applyVoiceFilters(res.data);
    } catch (err) {
      setVoiceError(err);
    } finally {
      setVoiceState('idle');
    }
  }

  async function startRecording() {
    setVoiceError(null);
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      setVoiceError({
        message: 'Trình duyệt không hỗ trợ ghi âm trực tiếp qua micro.',
      });
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      streamRef.current = stream;
      const mimeType = pickRecorderMime();
      const recorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);
      recorderRef.current = recorder;
      chunksRef.current = [];
      recorder.ondataavailable = (event) => {
        if (event.data && event.data.size > 0) chunksRef.current.push(event.data);
      };
      recorder.onstop = () => {
        clearInterval(timerRef.current);
        stream.getTracks().forEach((track) => track.stop());
        streamRef.current = null;
        const resolvedMime = (recorder.mimeType || mimeType || 'audio/webm').split(';')[0];
        const blob = new Blob(chunksRef.current, { type: resolvedMime });
        chunksRef.current = [];
        const ext = fileExtensionForMime(resolvedMime);
        submitVoiceAudio(blob, `voice-search.${ext}`);
      };
      recorder.start();
      setRecordSeconds(0);
      setVoiceState('recording');
      timerRef.current = setInterval(() => {
        setRecordSeconds((s) => {
          if (s >= 29) {
            stopRecording();
            return 30;
          }
          return s + 1;
        });
      }, 1000);
    } catch {
      setVoiceError({
        message: 'Không thể truy cập micro. Vui lòng cấp quyền micro cho trình duyệt rồi thử lại.',
      });
    }
  }

  function stopRecording() {
    clearInterval(timerRef.current);
    if (recorderRef.current && recorderRef.current.state !== 'inactive') {
      recorderRef.current.stop();
    }
  }

  function clearVoiceFilter() {
    setVoiceResult(null);
    setVoiceError(null);
    setParams({ date }, { preventScrollReset: true });
  }

  const districtOptions =
    query.district && !districts.includes(query.district)
      ? [query.district, ...districts]
      : districts;
  const customMaxPrice =
    query.maxPrice && !PRESET_PRICES.includes(String(query.maxPrice)) ? String(query.maxPrice) : '';
  const fromOptions =
    from && !TIME_OPTIONS.includes(from) ? [from, ...TIME_OPTIONS.slice(0, -1)] : TIME_OPTIONS.slice(0, -1);
  const voiceSportName =
    voiceResult?.filters?.sportTypeId &&
    sports.data?.data?.find((s) => String(s.id) === String(voiceResult.filters.sportTypeId))?.name;

  function search(event) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    update(Object.fromEntries(data));
    document.getElementById('pitch-results').scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  return (
    <div className="container explore-page">
      <section className="explore-top">
        <div className="hero">
          <div className="hero-photo" />
          <div className="hero-content">
            <h1>
              Đủ đội rồi. <em>Tìm sân thôi.</em>
            </h1>
          </div>
        </div>

        <form
          className="search-panel"
          onSubmit={search}
          key={params.get('keyword') + ':' + params.get('district') + ':' + date}
        >
          <label className="search-field search-keyword">
            <Search size={18} aria-hidden="true" />
            <span>
              <small>Tìm sân</small>
              <input
                name="keyword"
                defaultValue={query.keyword}
                placeholder="Tên sân, địa chỉ…"
                aria-label="Tìm tên sân hoặc địa chỉ"
              />
            </span>
          </label>
          <label className="search-field">
            <MapPin size={18} aria-hidden="true" />
            <span>
              <small>Khu vực</small>
              <select
                name="district"
                value={query.district}
                onChange={(e) => update({ district: e.target.value })}
                aria-label="Khu vực"
              >
                <option value="">Tất cả khu vực</option>
                {districtOptions.map((d) => (
                  <option key={d} value={d}>
                    {d}
                  </option>
                ))}
              </select>
            </span>
          </label>
          <label className="search-field">
            <CalendarDays size={18} aria-hidden="true" />
            <span>
              <small>Ngày ra sân</small>
              <input
                name="date"
                type="date"
                min={localDate()}
                max={addDays(localDate(), 30)}
                defaultValue={date}
                aria-label="Ngày ra sân"
                required
              />
            </span>
          </label>
          <div className="search-actions">
            <Button type="submit">
              <Search size={16} aria-hidden="true" /> Tìm sân
            </Button>
            {voiceState === 'recording' ? (
              <Button
                type="button"
                className="voice-mic-btn recording"
                onClick={stopRecording}
                title={`Dừng ghi âm và tìm sân (00:${String(recordSeconds).padStart(2, '0')})`}
                aria-label={`Dừng ghi âm và tìm sân (00:${String(recordSeconds).padStart(2, '0')})`}
              >
                <Square size={15} fill="currentColor" aria-hidden="true" />
              </Button>
            ) : (
              <Button
                type="button"
                className="voice-mic-btn"
                loading={voiceState === 'processing'}
                onClick={startRecording}
                title={voiceState === 'processing' ? 'AI đang nhận dạng giọng nói…' : 'Tìm sân bằng giọng nói AI'}
                aria-label="Tìm sân bằng giọng nói AI"
              >
                {voiceState === 'processing' ? null : <Mic size={18} aria-hidden="true" />}
              </Button>
            )}
          </div>
        </form>

        <div className="quick-locations">
          <span>Gợi ý gần bạn:</span>
          {['Cầu Giấy', 'Nam Từ Liêm', 'Tây Hồ'].map((d) => (
            <button
              key={d}
              type="button"
              className={query.district === d ? 'active' : ''}
              onClick={() => update({ district: query.district === d ? '' : d })}
            >
              {d}
            </button>
          ))}
        </div>

        {voiceError && <ErrorBox error={voiceError} />}

        {voiceResult && (
          <div className="voice-result-banner" role="status">
            <div className="voice-result-head">
              <strong>
                <Sparkles size={15} aria-hidden="true" /> Tìm kiếm giọng nói AI
              </strong>
              <button type="button" className="text-button" onClick={clearVoiceFilter}>
                <X size={14} aria-hidden="true" /> Xóa lọc giọng nói
              </button>
            </div>
            {voiceResult.transcript && (
              <p className="voice-transcript">“{voiceResult.transcript}”</p>
            )}
            <div className="voice-filter-pills">
              {voiceSportName && <span className="voice-pill">Môn: {voiceSportName}</span>}
              {voiceResult.filters.district && (
                <span className="voice-pill">Khu vực: {voiceResult.filters.district}</span>
              )}
              {voiceResult.filters.date && (
                <span className="voice-pill">Ngày: {voiceResult.filters.date}</span>
              )}
              {voiceResult.filters.from && (
                <span className="voice-pill">Từ giờ: {voiceResult.filters.from}</span>
              )}
              {voiceResult.filters.maxPrice && (
                <span className="voice-pill">
                  Giá tối đa: {money(Number(voiceResult.filters.maxPrice))}/giờ
                </span>
              )}
              {voiceResult.filters.keyword && (
                <span className="voice-pill">Từ khóa: {voiceResult.filters.keyword}</span>
              )}
            </div>
            {voiceResult.warnings.length > 0 && (
              <ul className="voice-warnings">
                {voiceResult.warnings.map((w, idx) => (
                  <li key={idx}>
                    <AlertTriangle size={13} aria-hidden="true" /> {w}
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </section>

      <section id="pitch-results" className="results-section">
        <div className="section-heading">
          <h2>Cơ sở phù hợp</h2>
          <span className="results-count">
            {resource.data ? `${resource.data.meta.total} cơ sở` : 'Đang tìm…'}
          </span>
        </div>

        {/* Horizontal filter bar above full-width grid */}
        <div className="filter-bar" role="region" aria-label="Bộ lọc tìm kiếm">
          <div className="filter-chips" role="group" aria-label="Số người mỗi đội">
            {[
              ['', 'Tất cả loại sân'],
              ['5', 'Sân 5'],
              ['7', 'Sân 7'],
              ['11', 'Sân 11'],
            ].map(([val, label]) => (
              <button
                key={val || 'all'}
                type="button"
                className={query.teamSize === val ? 'chip selected' : 'chip'}
                aria-pressed={query.teamSize === val}
                onClick={() => update({ teamSize: val })}
              >
                {label}
              </button>
            ))}
            <button
              type="button"
              className={onlyAvailable ? 'chip selected' : 'chip'}
              aria-pressed={onlyAvailable}
              onClick={() => update({ available: onlyAvailable ? '' : '1' })}
            >
              Còn giờ trống
            </button>
            {from && to && to > from && (
              <button
                type="button"
                className={exactInterval ? 'chip selected' : 'chip'}
                aria-pressed={exactInterval}
                onClick={() => update({ exact: exactInterval ? '' : '1' })}
                title="Bật để chỉ hiện cơ sở có sân trống liên tục trọn khoảng từ giờ đến giờ đã chọn"
              >
                Trống trọn {from}–{to}
              </button>
            )}
          </div>

          <div className="filter-controls">
            <select
              aria-label="Môn thể thao"
              value={query.sportTypeId}
              onChange={(e) => update({ sportTypeId: e.target.value, teamSize: '' })}
            >
              <option value="">Tất cả môn</option>
              {sports.data?.data.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>

            <select
              aria-label="Thành phố"
              value={query.city}
              onChange={(e) => update({ city: e.target.value, district: '' })}
            >
              <option value="">Tất cả thành phố</option>
              <option value="Hà Nội">Hà Nội</option>
              <option value="Hồ Chí Minh">Hồ Chí Minh</option>
              <option value="Đà Nẵng">Đà Nẵng</option>
            </select>

            <select
              aria-label="Giá sân tối đa"
              value={query.maxPrice}
              onChange={(e) => update({ maxPrice: e.target.value })}
            >
              <option value="">Mọi mức giá</option>
              {customMaxPrice && (
                <option value={customMaxPrice}>
                  Đến {money(Number(customMaxPrice))}/giờ
                </option>
              )}
              <option value="300000">Đến 300.000đ/giờ</option>
              <option value="400000">Đến 400.000đ/giờ</option>
              <option value="600000">Đến 600.000đ/giờ</option>
            </select>

            <select
              aria-label="Từ giờ trống"
              value={from}
              onChange={(e) => update({ from: e.target.value })}
            >
              <option value="">Từ giờ</option>
              {fromOptions.map((t) => (
                <option key={t} value={t}>
                  Từ {t}
                </option>
              ))}
            </select>

            <select
              aria-label="Đến giờ trống"
              value={to}
              onChange={(e) => update({ to: e.target.value })}
            >
              <option value="">Đến giờ</option>
              {TIME_OPTIONS.filter((t) => !from || t > from).map((t) => (
                <option key={t} value={t}>
                  Đến {t}
                </option>
              ))}
            </select>

            <select
              aria-label="Sắp xếp sân"
              value={query.sort}
              onChange={(e) => update({ sort: e.target.value })}
            >
              <option value="-rating,minPrice">Đánh giá cao nhất</option>
              <option value="minPrice,name">Giá tăng dần</option>
              <option value="-minPrice,name">Giá giảm dần</option>
              <option value="name">Tên A → Z</option>
            </select>

            {hasFilters && (
              <button
                type="button"
                className="text-button filter-reset"
                onClick={() => setParams({ date })}
              >
                <X size={14} aria-hidden="true" /> Đặt lại
              </button>
            )}
          </div>
        </div>

        {sports.error && <ErrorBox error={sports.error} retry={sports.reload} />}

        {resource.loading ? (
          <Loading cards />
        ) : resource.error ? (
          <ErrorBox error={resource.error} retry={resource.reload} />
        ) : resource.data.data.length === 0 ? (
          <EmptyState
            icon={Search}
            title="Chưa tìm thấy sân phù hợp"
            action={
              <Button variant="outline" onClick={() => setParams({ date })}>
                Xóa bộ lọc
              </Button>
            }
          >
            Thử chọn khu vực khác hoặc mở rộng mức giá để xem thêm sân trống.
          </EmptyState>
        ) : (
          <>
            <div className="pitch-grid">
              {resource.data.data.map((venue) => (
                <VenueCard
                  key={venue.id}
                  venue={venue}
                  date={date}
                  from={from}
                  to={to}
                  teamSize={query.teamSize}
                  sportTypeId={query.sportTypeId}
                />
              ))}
            </div>
            <div className="pagination">
              <span>
                Trang {resource.data.meta.page} / {resource.data.meta.totalPages}
              </span>
              <div>
                <button
                  className="icon-button"
                  aria-label="Trang trước"
                  disabled={!resource.data.links.prev}
                  onClick={() => {
                    const p = new URLSearchParams(params);
                    p.set('page', String(Number(query.page) - 1));
                    setParams(p, { preventScrollReset: true });
                  }}
                >
                  <ChevronLeft size={18} aria-hidden="true" />
                </button>
                <span className="current-page">{query.page}</span>
                <button
                  className="icon-button"
                  aria-label="Trang tiếp theo"
                  disabled={!resource.data.links.next}
                  onClick={() => {
                    const p = new URLSearchParams(params);
                    p.set('page', String(Number(query.page) + 1));
                    setParams(p, { preventScrollReset: true });
                  }}
                >
                  <ChevronRight size={18} aria-hidden="true" />
                </button>
              </div>
            </div>
          </>
        )}
      </section>
    </div>
  );
}

function VenueCard({ venue: pitch, date, from, to, teamSize, sportTypeId }) {
  const href = `/co-so/${pitch.id}?${new URLSearchParams({
    date,
    ...(from ? { from } : {}),
    ...(to ? { to } : {}),
    ...(teamSize ? { teamSize } : {}),
    ...(sportTypeId ? { sportTypeId } : {}),
  })}`;
  return (
    <article className="pitch-card">
      <Link className="card-image" to={href} tabIndex={-1} aria-hidden="true">
        <img src={imageFor(pitch.imageKey)} alt="" loading="lazy" />
        {pitch.rating >= 4.8 && <span className="card-pick">Nổi bật</span>}
      </Link>
      <div className="card-body">
        <div className="card-location">
          <MapPin size={14} aria-hidden="true" />
          <span>
            {pitch.district} · {pitch.courtCount} sân
          </span>
          <span className="card-rating">
            <Star size={14} fill="currentColor" aria-hidden="true" /> {pitch.rating.toFixed(1)}{' '}
            <small>({pitch.reviewCount})</small>
          </span>
        </div>
        <h3>
          <Link to={href}>{pitch.name}</Link>
        </h3>
        <p className="card-pitch-types">
          {pitch.courtTypes
            .map(
              (item) =>
                `${item.count} sân ${item.teamSize ? item.teamSize + ' người' : item.sportName}`,
            )
            .join(' · ') || 'Chưa có sân đang hoạt động'}
        </p>
        <div className="card-bottom">
          <div>
            <small>Giá từ</small>
            <strong>
              {pitch.minPrice === null ? 'Chưa có giá' : money(pitch.minPrice)}
              {pitch.minPrice !== null && <span> / giờ</span>}
            </strong>
          </div>
          <Link className="card-arrow" to={href} aria-label={`Xem ${pitch.name}`}>
            <ArrowUpRight size={18} aria-hidden="true" />
          </Link>
        </div>
      </div>
    </article>
  );
}
