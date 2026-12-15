import { useEffect, useState } from 'react';
import { RefreshCw, ShieldCheck, UserRound } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { identityApi, ownerRequestApi } from '../api/services';
import { Button, Field, ErrorBox, EmptyState } from '../components/ui';
import { clockTime, displayDate } from '../../../../packages/shared/time';
import { maskSensitiveLast3 } from '../../../../packages/shared/mask';
export default function Account() {
  const { user, openLogin, setUser } = useAuth();
  return (
    <div className="container page">
      <div className="page-heading">
        <h1>Hồ sơ thành viên</h1>
      </div>
      {user ? (
        <ProfileForm key={user.id} user={user} onSaved={setUser} />
      ) : (
        <EmptyState
          icon={UserRound}
          title="Đăng nhập để xem hồ sơ"
          action={<Button onClick={openLogin}>Đăng nhập</Button>}
        />
      )}
    </div>
  );
}
function ProfileForm({ user, onSaved }) {
  const [fullName, setFullName] = useState(user.fullName),
    [phone, setPhone] = useState(user.phone),
    [error, setError] = useState(null),
    [busy, setBusy] = useState(false),
    [syncing, setSyncing] = useState(false),
    [success, setSuccess] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    setSyncing(true);
    identityApi
      .me(controller.signal)
      .then((res) => {
        if (!res?.data) return;
        setFullName(res.data.fullName);
        setPhone(res.data.phone);
        onSaved(res.data);
      })
      .catch((err) => {
        if (err?.name !== 'AbortError') setError(err);
      })
      .finally(() => {
        setSyncing(false);
      });
    return () => controller.abort();
  }, [onSaved]);

  async function refreshProfile() {
    setSyncing(true);
    setError(null);
    try {
      const res = await identityApi.me();
      if (res?.data) {
        setFullName(res.data.fullName);
        setPhone(res.data.phone);
        onSaved(res.data);
      }
    } catch (e) {
      setError(e);
    } finally {
      setSyncing(false);
    }
  }
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setSuccess(false);
    try {
      onSaved((await identityApi.update({ fullName, phone })).data);
      setSuccess(true);
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="account-layout">
      <aside className="profile-card">
        <div className="profile-avatar">{user.fullName.charAt(0)}</div>
        <h2>{user.fullName}</h2>
        <p>{user.email}</p>
        <span className="tiny-badge">
          {{ CUSTOMER: 'Người chơi', OWNER: 'Chủ sân', ADMIN: 'Quản trị viên' }[user.role]}
        </span>
      </aside>
      <form className="surface form-stack" onSubmit={submit}>
        <div className="section-heading">
          <h2>Thông tin cá nhân</h2>
          <button
            type="button"
            className="text-button"
            disabled={syncing || busy}
            onClick={refreshProfile}
          >
            <RefreshCw size={14} className={syncing ? 'spin' : ''} /> Đồng bộ hồ sơ
          </button>
        </div>
        <Field label="Họ và tên">
          <input
            required
            minLength={2}
            maxLength={80}
            autoComplete="name"
            value={fullName}
            onChange={(e) => setFullName(e.target.value)}
          />
        </Field>
        <Field label="Số điện thoại">
          <input
            required
            type="tel"
            pattern="0[0-9]{9}"
            maxLength={10}
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
          />
        </Field>
        <Field label="Email đăng nhập">
          <input type="email" value={user.email} readOnly />
        </Field>
        <ErrorBox error={error} />
        {success && (
          <p className="success-notice" role="status">
            Đã lưu thông tin cá nhân.
          </p>
        )}
        <Button type="submit" loading={busy}>
          Lưu thay đổi
        </Button>
      </form>
      {(user.role === 'CUSTOMER' || user.role === 'OWNER') && <OwnerUpgradeCard user={user} />}
    </div>
  );
}

const REQUEST_STATUS_LABEL = {
  PENDING: 'Đang chờ Admin duyệt',
  APPROVED: 'Đã duyệt lên Chủ sân',
  REJECTED: 'Bị từ chối',
};

const ROLE_LABEL = {
  CUSTOMER: 'Người chơi (CUSTOMER)',
  OWNER: 'Chủ sân (OWNER)',
  ADMIN: 'Quản trị viên (ADMIN)',
};

function OwnerRequestMaskedSummary({ req, title }) {
  return (
    <div className="kyc-summary-box">
      {title && <h3 className="kyc-subhead">{title}</h3>}
      <div className="kyc-meta-top">
        <strong>{req.businessName}</strong>
        <span className={`tiny-badge status-chip-${String(req.status || '').toLowerCase()}`}>
          {REQUEST_STATUS_LABEL[req.status] || req.status}
        </span>
      </div>
      <dl className="kyc-detail-grid">
        <div>
          <dt>Người gửi</dt>
          <dd>
            {req.applicantFullName || req.userFullName || '—'} (
            {req.applicantEmail || req.userEmail || '—'})
          </dd>
        </div>
        <div>
          <dt>SĐT liên hệ cơ sở</dt>
          <dd>{req.phone || '—'}</dd>
        </div>
        <div>
          <dt>Số CCCD (12 số)</dt>
          <dd className="mono">{maskSensitiveLast3(req.idCardNumberMasked || req.idCardNumber)}</dd>
        </div>
        <div>
          <dt>Số GPKD / Mã số thuế</dt>
          <dd className="mono">{maskSensitiveLast3(req.businessLicenseNumber)}</dd>
        </div>
        <div>
          <dt>Số GCN đủ ĐK KD thể thao</dt>
          <dd className="mono">
            {req.sportsLicenseNumber ? maskSensitiveLast3(req.sportsLicenseNumber) : 'Không có'}
          </dd>
        </div>
        <div>
          <dt>Tên ngân hàng</dt>
          <dd>{req.bankName || 'Chưa cung cấp'}</dd>
        </div>
        <div>
          <dt>Số tài khoản</dt>
          <dd className="mono">
            {maskSensitiveLast3(req.bankAccountNumberMasked || req.bankAccountNumber)}
          </dd>
        </div>
        <div>
          <dt>Tên chủ tài khoản</dt>
          <dd>{req.bankAccountHolder || 'Chưa cung cấp'}</dd>
        </div>
      </dl>
      {req.note && <p className="muted">Mô tả cơ sở: {req.note}</p>}
      {req.reviewNote && <p className="muted">Ghi chú từ Admin: “{req.reviewNote}”</p>}
      {req.createdAt && (
        <small className="muted">
          Gửi lúc {clockTime(req.createdAt)} ngày {displayDate(req.createdAt)}
          {req.reviewedAt
            ? ` · Xử lý lúc ${clockTime(req.reviewedAt)} ngày ${displayDate(req.reviewedAt)}`
            : ''}
        </small>
      )}
    </div>
  );
}

function OwnerUpgradeCard({ user }) {
  const [requests, setRequests] = useState([]);
  const [businessName, setBusinessName] = useState('');
  const [phone, setPhone] = useState(user.phone || '');
  const [note, setNote] = useState('');
  const [idCardNumber, setIdCardNumber] = useState('');
  const [businessLicenseNumber, setBusinessLicenseNumber] = useState('');
  const [sportsLicenseNumber, setSportsLicenseNumber] = useState('');
  const [bankName, setBankName] = useState('');
  const [bankAccountNumber, setBankAccountNumber] = useState('');
  const [bankAccountHolder, setBankAccountHolder] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [success, setSuccess] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    ownerRequestApi
      .mine(controller.signal)
      .then((res) => setRequests(res?.data || []))
      .catch(() => {})
      .finally(() => setLoading(false));
    return () => controller.abort();
  }, []);

  const latest = requests[0] || null;
  const hasPending = latest?.status === 'PENDING';
  const isOwner = user.role === 'OWNER';

  // Hide the card for pre-existing OWNER accounts that have no submitted upgrade requests.
  if (isOwner && !loading && requests.length === 0) return null;

  async function submitRequest(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setSuccess('');
    try {
      const res = await ownerRequestApi.submit({
        businessName: businessName.trim(),
        phone: phone.trim(),
        note: note.trim() || null,
        idCardNumber: idCardNumber.trim(),
        businessLicenseNumber: businessLicenseNumber.trim(),
        sportsLicenseNumber: sportsLicenseNumber.trim() || null,
        bankName: bankName.trim(),
        bankAccountNumber: bankAccountNumber.trim(),
        bankAccountHolder: bankAccountHolder.trim(),
      });
      if (res?.data) {
        setRequests((prev) => [res.data, ...prev]);
        setBusinessName('');
        setNote('');
        setIdCardNumber('');
        setBusinessLicenseNumber('');
        setSportsLicenseNumber('');
        setBankName('');
        setBankAccountNumber('');
        setBankAccountHolder('');
        setSuccess('Đã gửi yêu cầu nâng quyền Chủ sân. Vui lòng chờ Quản trị viên xét duyệt.');
      }
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="surface form-stack" style={{ gridColumn: '1 / -1' }}>
      <div className="section-heading">
        <h2>
          <ShieldCheck size={20} aria-hidden="true" />{' '}
          {isOwner ? 'Hồ sơ yêu cầu nâng quyền Chủ sân của bạn' : 'Đăng ký trở thành Chủ sân (OWNER)'}
        </h2>
        {latest && (
          <span className="tiny-badge">{REQUEST_STATUS_LABEL[latest.status] || latest.status}</span>
        )}
      </div>
      {loading ? (
        <p className="muted">Đang tải trạng thái yêu cầu…</p>
      ) : isOwner || hasPending ? (
        <div className="form-stack">
          <p className="muted">
            {isOwner
              ? 'Tài khoản của bạn đã được nâng quyền Chủ sân. Các thông tin nhạy cảm bên dưới được che tự động, chỉ hiển thị 3 ký tự cuối để bảo mật.'
              : 'Yêu cầu của bạn đang chờ Quản trị viên xác minh. Các thông tin nhạy cảm bên dưới được che tự động, chỉ hiển thị 3 ký tự cuối.'}
          </p>
          {requests.map((req, idx) => (
            <OwnerRequestMaskedSummary
              key={req.id}
              req={req}
              title={idx === 0 ? 'Yêu cầu gần nhất' : `Yêu cầu trước đó #${requests.length - idx}`}
            />
          ))}
        </div>
      ) : (
        <>
          {latest?.status === 'REJECTED' && (
            <OwnerRequestMaskedSummary
              req={latest}
              title="Yêu cầu gần nhất đã bị từ chối (bạn có thể bổ sung hồ sơ và gửi lại)"
            />
          )}

          <div className="kyc-prefill-box">
            <h3 className="kyc-subhead">Thông tin tài khoản sẵn có (tự động đính kèm)</h3>
            <dl className="kyc-detail-grid">
              <div>
                <dt>Họ và tên</dt>
                <dd>{user.fullName}</dd>
              </div>
              <div>
                <dt>Email đăng nhập</dt>
                <dd>{user.email}</dd>
              </div>
              <div>
                <dt>Số điện thoại tài khoản</dt>
                <dd>{user.phone || 'Chưa cập nhật'}</dd>
              </div>
              <div>
                <dt>Vai trò hiện tại</dt>
                <dd>{ROLE_LABEL[user.role] || user.role}</dd>
              </div>
            </dl>
          </div>

          <form className="form-stack" onSubmit={submitRequest}>
            <h3 className="kyc-subhead">1. Thông tin cơ sở thể thao</h3>
            <div className="form-columns">
              <Field label="Tên cơ sở / cụm sân">
                <input
                  required
                  minLength={2}
                  maxLength={160}
                  placeholder="VD: Cụm Sân Cầu Lông Cầu Giấy"
                  value={businessName}
                  onChange={(e) => setBusinessName(e.target.value)}
                />
              </Field>
              <Field label="Số điện thoại liên hệ">
                <input
                  required
                  type="tel"
                  pattern="0[0-9]{9}"
                  maxLength={10}
                  placeholder="VD: 0901234567"
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                />
              </Field>
            </div>
            <Field label="Mô tả cơ sở (tùy chọn)">
              <textarea
                rows={2}
                maxLength={500}
                placeholder="Địa chỉ, số lượng sân, giờ mở cửa…"
                value={note}
                onChange={(e) => setNote(e.target.value)}
              />
            </Field>

            <h3 className="kyc-subhead">2. Hồ sơ pháp lý & định danh chủ sân (KYC)</h3>
            <div className="form-columns">
              <Field label="Số CCCD (12 số)">
                <input
                  required
                  inputMode="numeric"
                  pattern="[0-9]{12}"
                  minLength={12}
                  maxLength={12}
                  placeholder="Nhập đúng 12 chữ số CCCD"
                  value={idCardNumber}
                  onChange={(e) => setIdCardNumber(e.target.value.replace(/\D/g, '').slice(0, 12))}
                />
              </Field>
              <Field label="Số GPKD / Mã số thuế">
                <input
                  required
                  minLength={5}
                  maxLength={64}
                  placeholder="VD: 0101234567"
                  value={businessLicenseNumber}
                  onChange={(e) => setBusinessLicenseNumber(e.target.value)}
                />
              </Field>
            </div>
            <Field label="Số GCN đủ ĐK kinh doanh thể thao (tùy chọn)">
              <input
                maxLength={64}
                placeholder="VD: GCN-TT-2026-001 (nếu có)"
                value={sportsLicenseNumber}
                onChange={(e) => setSportsLicenseNumber(e.target.value)}
              />
            </Field>

            <h3 className="kyc-subhead">3. Tài khoản ngân hàng nhận thanh toán</h3>
            <div className="form-columns">
              <Field label="Tên ngân hàng">
                <input
                  required
                  maxLength={100}
                  placeholder="VD: Vietcombank, BIDV, Techcombank…"
                  value={bankName}
                  onChange={(e) => setBankName(e.target.value)}
                />
              </Field>
              <Field label="Số tài khoản">
                <input
                  required
                  inputMode="numeric"
                  pattern="[0-9]{6,20}"
                  minLength={6}
                  maxLength={20}
                  placeholder="6 đến 20 chữ số"
                  value={bankAccountNumber}
                  onChange={(e) =>
                    setBankAccountNumber(e.target.value.replace(/\D/g, '').slice(0, 20))
                  }
                />
              </Field>
            </div>
            <Field label="Tên chủ tài khoản">
              <input
                required
                maxLength={120}
                placeholder="VD: NGUYEN VAN A"
                value={bankAccountHolder}
                onChange={(e) => setBankAccountHolder(e.target.value)}
              />
            </Field>

            <ErrorBox error={error} />
            {success && (
              <p className="success-notice" role="status">
                {success}
              </p>
            )}
            <Button type="submit" loading={busy}>
              Gửi yêu cầu nâng quyền Chủ sân
            </Button>
          </form>
        </>
      )}
    </section>
  );
}
