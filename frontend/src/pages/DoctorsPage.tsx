import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  createDoctor,
  listDoctors,
  setDoctorEnabled,
  updateDoctor,
  type CreateDoctorRequest,
  type Doctor,
} from '../api/doctors';
import { useAuth } from '../auth/AuthContext';
import { initials } from '../App';
import DoctorForm from '../components/DoctorForm';
import Modal from '../components/Modal';
import { useToast } from '../components/Toast';

type StatusFilter = 'all' | 'active' | 'disabled';

export default function DoctorsPage() {
  const { isAdmin, doctorId } = useAuth();
  const toast = useToast();

  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<Doctor | null>(null);
  const [viewing, setViewing] = useState<Doctor | null>(null);
  const [confirmToggle, setConfirmToggle] = useState<Doctor | null>(null);
  const [togglingId, setTogglingId] = useState<number | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setDoctors(await listDoctors());
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load doctors');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const counts = useMemo(() => {
    const active = doctors.filter((d) => d.enabled).length;
    const departments = new Set(doctors.map((d) => (d.department ?? d.specialization).trim()).filter(Boolean)).size;
    return { total: doctors.length, active, disabled: doctors.length - active, departments };
  }, [doctors]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return doctors.filter((d) => {
      if (statusFilter === 'active' && !d.enabled) return false;
      if (statusFilter === 'disabled' && d.enabled) return false;
      if (!q) return true;
      return [
        d.fullName,
        d.specialization,
        d.department ?? '',
        d.licenseNumber,
        d.email,
        d.phone ?? '',
      ].some((v) => v.toLowerCase().includes(q));
    });
  }, [doctors, search, statusFilter]);

  async function save(req: CreateDoctorRequest) {
    if (editing) {
      const { email: _email, password: _password, ...profile } = req;
      await updateDoctor(editing.id, profile);
      toast.success(`Updated profile for ${req.fullName}`);
    } else {
      await createDoctor(req);
      toast.success(`Created doctor account for ${req.fullName}`);
    }
    closeForm();
    await load();
  }

  async function performToggle(d: Doctor) {
    setTogglingId(d.id);
    try {
      await setDoctorEnabled(d.id, !d.enabled);
      toast.success(`${d.fullName} is now ${!d.enabled ? 'active' : 'disabled'}`);
      setConfirmToggle(null);
      await load();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'Could not update doctor status');
    } finally {
      setTogglingId(null);
    }
  }

  const closeForm = () => {
    setAdding(false);
    setEditing(null);
  };

  return (
    <section>
      <div className="page-header">
        <div>
          <h2 className="page-title">Doctors</h2>
          <p className="page-subtitle">
            {isAdmin
              ? 'Manage medical staff profiles, credentials, specializations, and login access.'
              : 'Browse the clinic medical directory and colleague specializations.'}
          </p>
        </div>
        <div className="header-actions">
          <button type="button" className="btn" onClick={() => void load()} disabled={loading}>
            ↻ Refresh
          </button>
          {isAdmin && (
            <button type="button" className="btn primary" onClick={() => setAdding(true)}>
              + Add doctor
            </button>
          )}
        </div>
      </div>

      <div className="stats-grid">
        <button
          type="button"
          className={`stat-card ${statusFilter === 'all' ? 'active' : ''}`}
          onClick={() => setStatusFilter('all')}
        >
          <span className="stat-label">Total doctors</span>
          <span className="stat-value">{counts.total}</span>
          <span className="stat-meta">{counts.departments} specializations / departments</span>
        </button>

        <button
          type="button"
          className={`stat-card ${statusFilter === 'active' ? 'active' : ''}`}
          onClick={() => setStatusFilter('active')}
        >
          <span className="stat-label">Active staff</span>
          <span className="stat-value ok">{counts.active}</span>
          <span className="stat-meta">Available for patient assignments</span>
        </button>

        <button
          type="button"
          className={`stat-card ${statusFilter === 'disabled' ? 'active' : ''}`}
          onClick={() => setStatusFilter('disabled')}
        >
          <span className="stat-label">Disabled accounts</span>
          <span className="stat-value">{counts.disabled}</span>
          <span className="stat-meta">Locked out from new sessions</span>
        </button>
      </div>

      <div className="toolbar">
        <div className="search-box">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
            <circle cx="11" cy="11" r="8" />
            <path d="m21 21-4.35-4.35" />
          </svg>
          <input
            type="search"
            placeholder="Search name, specialization, department, license…"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          {search && (
            <button type="button" className="search-clear" aria-label="Clear search" onClick={() => setSearch('')}>
              ×
            </button>
          )}
        </div>

        <div className="filter-group">
          <button
            type="button"
            className={`pill-btn ${statusFilter === 'all' ? 'active' : ''}`}
            onClick={() => setStatusFilter('all')}
          >
            All ({counts.total})
          </button>
          <button
            type="button"
            className={`pill-btn ${statusFilter === 'active' ? 'active' : ''}`}
            onClick={() => setStatusFilter('active')}
          >
            Active ({counts.active})
          </button>
          <button
            type="button"
            className={`pill-btn ${statusFilter === 'disabled' ? 'active' : ''}`}
            onClick={() => setStatusFilter('disabled')}
          >
            Disabled ({counts.disabled})
          </button>
        </div>
      </div>

      {error && (
        <div className="banner error" role="alert">
          <span>{error}</span>
          <button type="button" className="btn sm" onClick={() => void load()}>
            Retry
          </button>
        </div>
      )}

      {loading && (
        <div className="skeleton-card" aria-label="Loading doctors">
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
        </div>
      )}

      {!loading && !error && filtered.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <circle cx="12" cy="8" r="4" />
              <path d="M4 20c0-4 4-6 8-6s8 2 8 6" />
            </svg>
          </span>
          <h3>{doctors.length === 0 ? 'No doctor profiles yet' : 'No matching doctors'}</h3>
          <p>
            {doctors.length === 0
              ? isAdmin
                ? 'Add your first doctor profile so patients and appointments can be assigned.'
                : 'An administrator has not added any doctor profiles yet.'
              : 'Try clearing your search or switching the status filter.'}
          </p>
          {doctors.length === 0 && isAdmin && (
            <button type="button" className="btn primary" onClick={() => setAdding(true)}>
              + Add first doctor
            </button>
          )}
        </div>
      )}

      {!loading && !error && filtered.length > 0 && (
        <div className="table-card">
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Doctor</th>
                  <th>Specialization</th>
                  <th>Department & Experience</th>
                  <th>Contact</th>
                  <th>Status</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((d) => {
                  const isSelf = doctorId !== null && d.id === doctorId;
                  return (
                    <tr key={d.id} className={isSelf ? 'highlight-row' : undefined}>
                      <td>
                        <div className="user-cell">
                          <span className="avatar lg">{initials(d.fullName.replace(/^Dr\.?\s+/i, ''))}</span>
                          <div>
                            <div className="cell-primary">
                              <span>{d.fullName}</span>
                              {isSelf && <span className="you-badge">You</span>}
                            </div>
                            <div className="cell-sub mono">License: {d.licenseNumber}</div>
                          </div>
                        </div>
                      </td>
                      <td>
                        <span className="tag">{d.specialization}</span>
                      </td>
                      <td>
                        <div>{d.department ?? 'General Clinic'}</div>
                        <div className="cell-sub">
                          {d.yearsExperience != null ? `${d.yearsExperience} yrs experience` : 'Experience not listed'}
                        </div>
                      </td>
                      <td>
                        <div>{d.email}</div>
                        <div className="cell-sub">{d.phone ?? 'No phone'}</div>
                      </td>
                      <td>
                        <span className={`status-pill ${d.enabled ? 'active' : 'disabled'}`}>
                          {d.enabled ? 'Active' : 'Disabled'}
                        </span>
                      </td>
                      <td>
                        <div className="row-actions">
                          <button type="button" className="btn sm" onClick={() => setViewing(d)}>
                            Details
                          </button>
                          {isAdmin && (
                            <>
                              <button type="button" className="btn sm" onClick={() => setEditing(d)}>
                                Edit
                              </button>
                              <button
                                type="button"
                                className={d.enabled ? 'btn sm danger' : 'btn sm primary'}
                                disabled={togglingId === d.id}
                                onClick={() => {
                                  if (d.enabled) setConfirmToggle(d);
                                  else void performToggle(d);
                                }}
                              >
                                {togglingId === d.id ? 'Updating…' : d.enabled ? 'Disable' : 'Enable'}
                              </button>
                            </>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {viewing && (
        <Modal
          title={viewing.fullName}
          subtitle={`${viewing.specialization}${viewing.department ? ` · ${viewing.department}` : ''}`}
          maxWidth={520}
          onClose={() => setViewing(null)}
        >
          <dl className="detail-grid" style={{ margin: 0 }}>
            <div className="detail-item">
              <dt>Status</dt>
              <dd>
                <span className={`status-pill ${viewing.enabled ? 'active' : 'disabled'}`}>
                  {viewing.enabled ? 'Active' : 'Disabled'}
                </span>
              </dd>
            </div>
            <div className="detail-item">
              <dt>License Number</dt>
              <dd className="mono">{viewing.licenseNumber}</dd>
            </div>
            <div className="detail-item">
              <dt>Email</dt>
              <dd>{viewing.email}</dd>
            </div>
            <div className="detail-item">
              <dt>Phone</dt>
              <dd>{viewing.phone ?? '—'}</dd>
            </div>
            <div className="detail-item">
              <dt>Experience</dt>
              <dd>{viewing.yearsExperience != null ? `${viewing.yearsExperience} years` : '—'}</dd>
            </div>
            <div className="detail-item">
              <dt>Profile ID</dt>
              <dd className="mono">#{viewing.id}</dd>
            </div>
            <div className="detail-item full">
              <dt>Clinical Bio</dt>
              <dd style={{ whiteSpace: 'pre-wrap', color: 'var(--fg-secondary)' }}>
                {viewing.bio ?? 'No biography provided.'}
              </dd>
            </div>
          </dl>
          <div className="actions">
            {isAdmin && (
              <button
                type="button"
                className="btn"
                onClick={() => {
                  const doc = viewing;
                  setViewing(null);
                  setEditing(doc);
                }}
              >
                Edit profile
              </button>
            )}
            <button type="button" className="btn primary" onClick={() => setViewing(null)}>
              Close
            </button>
          </div>
        </Modal>
      )}

      {(adding || editing) && (
        <Modal
          title={editing ? 'Edit doctor profile' : 'Add new doctor'}
          subtitle={
            editing
              ? `Updating profile for ${editing.fullName}`
              : 'Creates both the staff login account and clinical doctor profile.'
          }
          onClose={closeForm}
        >
          <DoctorForm doctor={editing} onSubmit={save} onCancel={closeForm} />
        </Modal>
      )}

      {confirmToggle && (
        <Modal
          title="Disable doctor account"
          subtitle="Disabling blocks login and patient-service access immediately."
          maxWidth={460}
          onClose={() => togglingId === null && setConfirmToggle(null)}
        >
          <p style={{ marginTop: 0 }}>
            Disable <strong>{confirmToggle.fullName}</strong> ({confirmToggle.email})? Existing patient assignments are
            preserved, and you can re-enable the account anytime.
          </p>
          <div className="actions">
            <button
              type="button"
              className="btn"
              onClick={() => setConfirmToggle(null)}
              disabled={togglingId !== null}
            >
              Cancel
            </button>
            <button
              type="button"
              className="btn danger"
              onClick={() => void performToggle(confirmToggle)}
              disabled={togglingId !== null}
            >
              {togglingId !== null ? 'Disabling…' : 'Disable account'}
            </button>
          </div>
        </Modal>
      )}
    </section>
  );
}
