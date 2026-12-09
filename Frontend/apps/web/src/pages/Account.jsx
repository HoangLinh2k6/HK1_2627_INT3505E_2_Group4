import { useEffect, useState } from 'react';
import { RefreshCw, UserRound } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { identityApi, ownerRequestApi } from '../api/services';
import { Button, Field, ErrorBox, EmptyState } from '../components/ui';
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
      {user.role === 'CUSTOMER' && <OwnerUpgradeCard user={user} />}
    </div>
  );
}

const REQUEST_STATUS_LABEL = {
  PENDING: 'Đang chờ Admin duyệt',
  APPROVED: 'Đã duyệt lên Chủ sân',
  REJECTED: 'Bị từ chối',
};

function OwnerUpgradeCard({ user }) {
  const [requests, setRequests] = useState([]);
  const [businessName, setBusinessName] = useState('');
  const [phone, setPhone] = useState(user.phone || '');
  const [note, setNote] = useState('');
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

  async function submitRequest(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setSuccess('');
    try {
      const res = await ownerRequestApi.submit({ businessName, phone, note });
      if (res?.data) {
        setRequests((prev) => [res.data, ...prev]);
        setBusinessName('');
        setNote('');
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
        <h2>Đăng ký trở thành Chủ sân (OWNER)</h2>
        {latest && <span className="tiny-badge">{REQUEST_STATUS_LABEL[latest.status] || latest.status}</span>}
      </div>
      {loading ? (
        <p className="muted">Đang tải trạng thái yêu cầu...</p>
      ) : hasPending ? (
        <div>
          <p>
            Bạn đã gửi yêu cầu cho cơ sở <strong>{latest.businessName}</strong> ({latest.phone}).
            Quản trị viên sẽ kiểm tra và duyệt tài khoản của bạn.
          </p>
          {latest.note && <p className="muted">Ghi chú: {latest.note}</p>}
        </div>
      ) : (
        <>
          {latest?.status === 'REJECTED' && (
            <p className="muted">
              Yêu cầu gần nhất ({latest.businessName}) đã bị từ chối
              {latest.reviewNote ? `: "${latest.reviewNote}"` : ''}. Bạn có thể bổ sung thông tin và gửi lại.
            </p>
          )}
          <form className="form-stack" onSubmit={submitRequest}>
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
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
              />
            </Field>
            <Field label="Mô tả cơ sở (tùy chọn)">
              <textarea
                rows={2}
                maxLength={500}
                placeholder="Địa chỉ, số lượng sân, giờ mở cửa..."
                value={note}
                onChange={(e) => setNote(e.target.value)}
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
