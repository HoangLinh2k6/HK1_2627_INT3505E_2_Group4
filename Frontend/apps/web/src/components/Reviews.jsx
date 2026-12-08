import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Star, Sparkles, ThumbsUp, AlertCircle } from 'lucide-react';
import { reviewApi, aiApi } from '../api/services';
import { useResource } from '../hooks/useResource';
import { useAuth } from '../context/AuthContext';
import { Button, Field, ErrorBox, Loading, EmptyState, Modal } from './ui';
import { Pagination } from './domain';
import { displayDate } from '../../../../packages/shared/time';

const SENTIMENT_META = {
  POSITIVE: { label: 'Tích cực', className: 'positive' },
  MIXED: { label: 'Đa chiều', className: 'mixed' },
  NEUTRAL: { label: 'Trung lập', className: 'neutral' },
  NEGATIVE: { label: 'Cần cải thiện', className: 'negative' },
};
export function ReviewForm({ venueId, bookingId, review, onClose, onSaved }) {
  const [rating, setRating] = useState(review?.rating || 5),
    [comment, setComment] = useState(review?.comment || ''),
    [error, setError] = useState(null),
    [busy, setBusy] = useState(false);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      if (review) await reviewApi.update(review.id, { rating, comment });
      else await reviewApi.create(venueId, { bookingId, rating, comment });
      onSaved();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal title={review ? 'Sửa đánh giá của bạn' : 'Trận đấu vừa rồi thế nào?'} onClose={onClose}>
      <form className="form-stack" onSubmit={submit}>
        <Field label="Điểm đánh giá">
          <select value={rating} onChange={(e) => setRating(Number(e.target.value))}>
            {[5, 4, 3, 2, 1].map((n) => (
              <option key={n} value={n}>
                {n} sao
              </option>
            ))}
          </select>
        </Field>
        <Field label="Nhận xét">
          <textarea
            required
            rows={4}
            minLength={3}
            maxLength={1000}
            value={comment}
            onChange={(e) => setComment(e.target.value)}
            placeholder="Chia sẻ về mặt sân, ánh sáng và trải nghiệm của đội bạn…"
          />
        </Field>
        <ErrorBox error={error} />
        <Button type="submit" loading={busy}>
          Lưu đánh giá
        </Button>
      </form>
    </Modal>
  );
}
export default function Reviews({ venueId, onChanged }) {
  const { user } = useAuth();
  const [page, setPage] = useState(1),
    [editing, setEditing] = useState(null),
    [deleting, setDeleting] = useState(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(null);
  const resource = useResource(
    (signal) => reviewApi.list(venueId, { page, limit: 6 }, signal),
    [venueId, page],
  );
  // Hide and skip AI review summary when fewer than 3 reviews exist.
  const totalReviews = resource.data?.meta?.total ?? 0;
  const hasEnoughReviews = totalReviews >= 3;
  const summary = useResource(
    (signal) =>
      hasEnoughReviews ? aiApi.reviewSummary(venueId, signal) : Promise.resolve(null),
    [venueId, hasEnoughReviews],
  );
  function saved() {
    setEditing(null);
    resource.reload();
    summary.reload();
    onChanged?.();
  }
  async function remove() {
    setBusy(true);
    setError(null);
    try {
      await reviewApi.remove(deleting.id);
      setDeleting(null);
      setPage(1);
      resource.reload();
      summary.reload();
      onChanged?.();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  const summaryData = summary.data?.data;
  const showSummaryCard =
    hasEnoughReviews &&
    (summary.loading || summary.error || summaryData?.status === 'READY');
  const sentimentInfo =
    SENTIMENT_META[summaryData?.sentiment] || SENTIMENT_META.NEUTRAL;
  return (
    <section className="reviews-section">
      <div className="section-heading">
        <div>
          <h2>Đánh giá từ người chơi</h2>
        </div>
        <Link className="button outline" to="/lich-dat?status=completed">
          Đánh giá từ lịch của tôi
        </Link>
      </div>

      {showSummaryCard && (
        <div className="surface ai-summary-card" aria-live="polite">
          <div className="ai-summary-head">
            <strong>
              <Sparkles size={16} aria-hidden="true" /> Tóm tắt đánh giá bởi AI
            </strong>
            {summaryData?.status === 'READY' && (
              <span className={`ai-sentiment ${sentimentInfo.className}`}>
                {sentimentInfo.label}
              </span>
            )}
          </div>
          {summary.loading ? (
            <p className="muted">AI đang tổng hợp đánh giá của người chơi…</p>
          ) : summary.error ? (
            <ErrorBox error={summary.error} retry={summary.reload} />
          ) : (
            <>
              <p className="ai-summary-text">{summaryData.summaryText}</p>
              {(summaryData.pros?.length > 0 || summaryData.cons?.length > 0) && (
                <div className="ai-pros-cons">
                  {summaryData.pros?.length > 0 && (
                    <div className="ai-list-box pros">
                      <span>
                        <ThumbsUp size={14} aria-hidden="true" /> Ưu điểm nổi bật
                      </span>
                      <ul>
                        {summaryData.pros.map((item, idx) => (
                          <li key={idx}>{item}</li>
                        ))}
                      </ul>
                    </div>
                  )}
                  {summaryData.cons?.length > 0 && (
                    <div className="ai-list-box cons">
                      <span>
                        <AlertCircle size={14} aria-hidden="true" /> Điểm cần lưu ý
                      </span>
                      <ul>
                        {summaryData.cons.map((item, idx) => (
                          <li key={idx}>{item}</li>
                        ))}
                      </ul>
                    </div>
                  )}
                </div>
              )}
              <small className="muted ai-summary-meta">
                Dựa trên {summaryData.reviewCount} đánh giá
                {summaryData.updatedAt ? ` · Cập nhật ${displayDate(summaryData.updatedAt)}` : ''}
                {summaryData.stale
                  ? ' · Đang hiển thị bản tóm tắt gần nhất do AI tạm bận'
                  : ''}
              </small>
            </>
          )}
        </div>
      )}
      {resource.loading ? (
        <Loading />
      ) : resource.error ? (
        <ErrorBox error={resource.error} retry={resource.reload} />
      ) : resource.data.data.length ? (
        <div className="review-grid">
          {resource.data.data.map((r) => (
            <article className="surface review-card" key={r.id}>
              <div className="review-heading">
                <strong>{r.fullName}</strong>
                <span>
                  <Star size={15} fill="currentColor" /> {r.rating}/5
                </span>
              </div>
              <p>{r.comment}</p>
              <small className="muted">{displayDate(r.createdAt)} · Đã trải nghiệm sân</small>
              {user?.id === r.userId && (
                <div className="button-row">
                  <button className="text-button" onClick={() => setEditing(r)}>
                    Sửa đánh giá
                  </button>
                  <button
                    className="text-button danger-text"
                    onClick={() => {
                      setError(null);
                      setDeleting(r);
                    }}
                  >
                    Xóa đánh giá
                  </button>
                </div>
              )}
            </article>
          ))}
        </div>
      ) : (
        <EmptyState title="Cơ sở chưa có đánh giá">
          Bạn có thể viết nhận xét sau khi hoàn thành lịch chơi.
        </EmptyState>
      )}
      <Pagination result={resource.data} onPage={setPage} />
      {editing && (
        <ReviewForm
          venueId={venueId}
          review={editing}
          onClose={() => setEditing(null)}
          onSaved={saved}
        />
      )}
      {deleting && (
        <Modal title="Xóa đánh giá của bạn?" onClose={() => setDeleting(null)}>
          <p>Bạn có thể viết lại đánh giá từ lịch đã hoàn thành.</p>
          <ErrorBox error={error} />
          <Button variant="danger" loading={busy} onClick={remove}>
            Xóa đánh giá
          </Button>
        </Modal>
      )}
    </section>
  );
}
