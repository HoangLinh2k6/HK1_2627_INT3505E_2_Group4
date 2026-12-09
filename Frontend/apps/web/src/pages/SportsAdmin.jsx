import { useState } from 'react';
import { sportApi, ownerRequestApi } from '../api/services';
import { useAuth } from '../context/AuthContext';
import { useResource } from '../hooks/useResource';
import { Button, Field, Modal, Loading, ErrorBox, EmptyState } from '../components/ui';
export default function SportsAdmin() {
  const { user, openLogin } = useAuth();
  const [tab, setTab] = useState('sports');
  return (
    <div className="container page">
      <div className="page-heading">
        <h1>Quản trị hệ thống</h1>
      </div>
      {user?.role === 'ADMIN' ? (
        <>
          <div className="tabs" style={{ marginBottom: '1rem' }}>
            <button
              type="button"
              className={tab === 'sports' ? 'active' : ''}
              onClick={() => setTab('sports')}
            >
              Môn thể thao
            </button>
            <button
              type="button"
              className={tab === 'owner-requests' ? 'active' : ''}
              onClick={() => setTab('owner-requests')}
            >
              Duyệt yêu cầu chủ sân
            </button>
          </div>
          {tab === 'sports' ? <Sports /> : <OwnerRequestsAdmin />}
        </>
      ) : (
        <EmptyState
          title="Dành cho quản trị viên"
          action={!user && <Button onClick={openLogin}>Đăng nhập</Button>}
        />
      )}
    </div>
  );
}

function OwnerRequestsAdmin() {
  const [statusFilter, setStatusFilter] = useState('PENDING');
  const [notes, setNotes] = useState({});
  const [busyId, setBusyId] = useState(null);
  const [actionError, setActionError] = useState(null);
  const resource = useResource(
    (signal) => ownerRequestApi.list(statusFilter ? { status: statusFilter } : {}, signal),
    [statusFilter],
  );

  async function handleAction(id, action) {
    setBusyId(id);
    setActionError(null);
    try {
      const note = notes[id] || '';
      if (action === 'approve') await ownerRequestApi.approve(id, note);
      else await ownerRequestApi.reject(id, note);
      resource.reload();
    } catch (e) {
      setActionError(e);
    } finally {
      setBusyId(null);
    }
  }

  const items = resource.data?.data || [];
  return (
    <>
      <div className="owner-toolbar">
        <span>{items.length} yêu cầu</span>
        <div className="button-row">
          {[
            ['PENDING', 'Chờ duyệt'],
            ['APPROVED', 'Đã duyệt'],
            ['REJECTED', 'Từ chối'],
            ['', 'Tất cả'],
          ].map(([val, label]) => (
            <Button
              key={val || 'all'}
              variant={statusFilter === val ? 'primary' : 'outline'}
              onClick={() => setStatusFilter(val)}
            >
              {label}
            </Button>
          ))}
        </div>
      </div>
      <ErrorBox error={actionError} />
      {resource.loading ? (
        <Loading />
      ) : resource.error ? (
        <ErrorBox error={resource.error} retry={resource.reload} />
      ) : items.length === 0 ? (
        <EmptyState title="Không có yêu cầu nâng quyền nào" />
      ) : (
        <div className="review-grid">
          {items.map((req) => (
            <article className="surface form-stack" key={req.id}>
              <div className="section-heading">
                <h2>{req.businessName}</h2>
                <span className="tiny-badge">{req.status}</span>
              </div>
              <p>
                <strong>Người gửi:</strong> {req.userFullName} ({req.userEmail}) — SĐT: {req.phone}
              </p>
              {req.note && <p className="muted">Mô tả: {req.note}</p>}
              {req.reviewNote && <p className="muted">Ghi chú duyệt: {req.reviewNote}</p>}
              {req.status === 'PENDING' && (
                <>
                  <Field label="Ghi chú duyệt (tùy chọn)">
                    <input
                      maxLength={500}
                      placeholder="VD: Đã xác minh thông tin cơ sở"
                      value={notes[req.id] || ''}
                      onChange={(e) => setNotes((prev) => ({ ...prev, [req.id]: e.target.value }))}
                    />
                  </Field>
                  <div className="button-row">
                    <Button
                      loading={busyId === req.id}
                      onClick={() => handleAction(req.id, 'approve')}
                    >
                      Duyệt lên Chủ sân
                    </Button>
                    <Button
                      variant="danger"
                      loading={busyId === req.id}
                      onClick={() => handleAction(req.id, 'reject')}
                    >
                      Từ chối
                    </Button>
                  </div>
                </>
              )}
            </article>
          ))}
        </div>
      )}
    </>
  );
}
function Sports() {
  const resource = useResource((signal) => sportApi.list(signal), []);
  const [editing, setEditing] = useState(null),
    [deleting, setDeleting] = useState(null),
    [error, setError] = useState(null),
    [busy, setBusy] = useState(false);
  async function remove() {
    setBusy(true);
    setError(null);
    try {
      await sportApi.remove(deleting.id);
      setDeleting(null);
      resource.reload();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <div className="owner-toolbar">
        <span>{resource.data?.data.length || 0} môn thể thao</span>
        <Button onClick={() => setEditing({})}>Thêm môn thể thao</Button>
      </div>
      {resource.loading ? (
        <Loading />
      ) : resource.error ? (
        <ErrorBox error={resource.error} retry={resource.reload} />
      ) : (
        <div className="review-grid">
          {resource.data.data.map((s) => (
            <article className="surface" key={s.id}>
              <h2>{s.name}</h2>
              <div className="button-row">
                <Button variant="outline" onClick={() => setEditing(s)}>
                  Sửa {s.name}
                </Button>
                <button
                  className="text-button danger-text"
                  onClick={() => {
                    setError(null);
                    setDeleting(s);
                  }}
                >
                  Xóa {s.name}
                </button>
              </div>
            </article>
          ))}
        </div>
      )}
      {editing && (
        <SportForm
          sport={editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null);
            resource.reload();
          }}
        />
      )}
      {deleting && (
        <Modal title="Xóa môn thể thao?" onClose={() => setDeleting(null)}>
          <p>{deleting.name}. Môn đang được sân sử dụng không thể xóa.</p>
          <ErrorBox error={error} />
          <Button variant="danger" loading={busy} onClick={remove}>
            Xác nhận xóa
          </Button>
        </Modal>
      )}
    </>
  );
}
function SportForm({ sport, onClose, onSaved }) {
  const [name, setName] = useState(sport.name || ''),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(null);
  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      if (sport.id) await sportApi.update(sport.id, { name });
      else await sportApi.create({ name });
      onSaved();
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal title={sport.id ? 'Sửa môn thể thao' : 'Thêm môn thể thao'} onClose={onClose}>
      <form className="form-stack" onSubmit={submit}>
        <Field label="Tên môn thể thao">
          <input
            required
            minLength={2}
            maxLength={80}
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
        </Field>
        <ErrorBox error={error} />
        <Button type="submit" loading={busy}>
          Lưu môn thể thao
        </Button>
      </form>
    </Modal>
  );
}
