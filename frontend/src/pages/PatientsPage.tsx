import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  claimPatient,
  createPatient,
  deletePatient,
  listPatients,
  updatePatient,
  type Patient,
  type PatientRequest,
} from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import { initials } from '../App';
import Modal from '../components/Modal';
import PatientForm from '../components/PatientForm';
import { useToast } from '../components/Toast';

type FilterMode = 'all' | 'assigned' | 'unassigned' | 'mine';

function ageFromDob(dob: string): number | null {
  const birth = new Date(dob);
  if (Number.isNaN(birth.getTime())) return null;
  const today = new Date();
  let age = today.getFullYear() - birth.getFullYear();
  const m = today.getMonth() - birth.getMonth();
  if (m < 0 || (m === 0 && today.getDate() < birth.getDate())) age--;
  return age >= 0 ? age : null;
}

export default function PatientsPage() {
  const { isAdmin, doctorId } = useAuth();
  const toast = useToast();

  const [patients, setPatients] = useState<Patient[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<FilterMode>('all');
  const [editing, setEditing] = useState<Patient | null>(null);
  const [adding, setAdding] = useState(false);
  const [deleting, setDeleting] = useState<Patient | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [claimingId, setClaimingId] = useState<number | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setPatients(await listPatients());
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load patients');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const counts = useMemo(() => {
    const assigned = patients.filter((p) => p.doctorId !== null).length;
    const unassigned = patients.length - assigned;
    const mine = doctorId != null ? patients.filter((p) => p.doctorId === doctorId).length : 0;
    return { total: patients.length, assigned, unassigned, mine };
  }, [patients, doctorId]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return patients.filter((p) => {
      if (filter === 'assigned' && p.doctorId === null) return false;
      if (filter === 'unassigned' && p.doctorId !== null) return false;
      if (filter === 'mine' && p.doctorId !== doctorId) return false;
      if (!q) return true;
      return [
        `#${p.id}`,
        p.firstName,
        p.lastName,
        `${p.firstName} ${p.lastName}`,
        p.email,
        p.phone ?? '',
        p.bloodGroup,
        p.gender,
        p.doctorName ?? '',
        p.department ?? '',
      ].some((v) => v.toLowerCase().includes(q));
    });
  }, [patients, search, filter, doctorId]);

  async function save(req: PatientRequest) {
    if (editing) {
      await updatePatient(editing.id, req);
      toast.success(`Updated ${req.firstName} ${req.lastName}`);
    } else {
      await createPatient(req);
      toast.success(`Added ${req.firstName} ${req.lastName}`);
    }
    setEditing(null);
    setAdding(false);
    await load();
  }

  async function confirmDelete() {
    if (!deleting) return;
    setDeletingBusy(true);
    try {
      const name = `${deleting.firstName} ${deleting.lastName}`;
      await deletePatient(deleting.id);
      setDeleting(null);
      setDeleteError(null);
      toast.success(`Deleted ${name}`);
      await load();
    } catch (e) {
      setDeleteError(e instanceof Error ? e.message : 'Delete failed');
    } finally {
      setDeletingBusy(false);
    }
  }

  async function claim(p: Patient) {
    setClaimingId(p.id);
    try {
      await claimPatient(p.id);
      toast.success(`Claimed ${p.firstName} ${p.lastName}`);
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'Claim failed');
    } finally {
      setClaimingId(null);
    }
    await load();
  }

  const closeForm = () => {
    setAdding(false);
    setEditing(null);
  };

  return (
    <section>
      <div className="page-header">
        <div>
          <h2 className="page-title">Patients</h2>
          <p className="page-subtitle">
            {isAdmin
              ? 'Manage clinic patient records, contact details, and doctor assignments.'
              : 'View your assigned patients and claim unassigned walk-ins.'}
          </p>
        </div>
        <div className="header-actions">
          <button type="button" className="btn" onClick={() => void load()} disabled={loading}>
            ↻ Refresh
          </button>
          <button type="button" className="btn primary" onClick={() => setAdding(true)}>
            + Add patient
          </button>
        </div>
      </div>

      <div className="stats-grid">
        <button
          type="button"
          className={`stat-card ${filter === 'all' ? 'active' : ''}`}
          onClick={() => setFilter('all')}
        >
          <span className="stat-label">Visible patients</span>
          <span className="stat-value">{counts.total}</span>
          <span className="stat-meta">{isAdmin ? 'Across entire clinic' : 'Assigned to you + unassigned'}</span>
        </button>

        {!isAdmin && doctorId !== null ? (
          <button
            type="button"
            className={`stat-card ${filter === 'mine' ? 'active' : ''}`}
            onClick={() => setFilter('mine')}
          >
            <span className="stat-label">My patients</span>
            <span className="stat-value accent">{counts.mine}</span>
            <span className="stat-meta">Currently under your care</span>
          </button>
        ) : (
          <button
            type="button"
            className={`stat-card ${filter === 'assigned' ? 'active' : ''}`}
            onClick={() => setFilter('assigned')}
          >
            <span className="stat-label">Assigned</span>
            <span className="stat-value ok">{counts.assigned}</span>
            <span className="stat-meta">Matched with a primary doctor</span>
          </button>
        )}

        <button
          type="button"
          className={`stat-card ${filter === 'unassigned' ? 'active' : ''}`}
          onClick={() => setFilter('unassigned')}
        >
          <span className="stat-label">Unassigned</span>
          <span className={`stat-value ${counts.unassigned > 0 ? 'warn' : ''}`}>{counts.unassigned}</span>
          <span className="stat-meta">
            {counts.unassigned > 0 ? 'Awaiting doctor assignment' : 'All patients assigned'}
          </span>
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
            placeholder="Search name, email, phone, blood group, doctor…"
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
            className={`pill-btn ${filter === 'all' ? 'active' : ''}`}
            onClick={() => setFilter('all')}
          >
            All ({counts.total})
          </button>
          {!isAdmin && doctorId !== null && (
            <button
              type="button"
              className={`pill-btn ${filter === 'mine' ? 'active' : ''}`}
              onClick={() => setFilter('mine')}
            >
              My patients ({counts.mine})
            </button>
          )}
          {isAdmin && (
            <button
              type="button"
              className={`pill-btn ${filter === 'assigned' ? 'active' : ''}`}
              onClick={() => setFilter('assigned')}
            >
              Assigned ({counts.assigned})
            </button>
          )}
          <button
            type="button"
            className={`pill-btn ${filter === 'unassigned' ? 'active' : ''}`}
            onClick={() => setFilter('unassigned')}
          >
            Unassigned ({counts.unassigned})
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
        <div className="skeleton-card" aria-label="Loading patients">
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
        </div>
      )}

      {!loading && !error && filtered.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" />
              <circle cx="9" cy="7" r="4" />
            </svg>
          </span>
          <h3>{patients.length === 0 ? 'No patient records yet' : 'No matching patients'}</h3>
          <p>
            {patients.length === 0
              ? 'Register your first patient to start tracking care and booking appointments.'
              : 'Try adjusting your search query or switching the active filter.'}
          </p>
          {patients.length === 0 ? (
            <button type="button" className="btn primary" onClick={() => setAdding(true)}>
              + Add first patient
            </button>
          ) : (
            <button
              type="button"
              className="btn"
              onClick={() => {
                setSearch('');
                setFilter('all');
              }}
            >
              Reset filters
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
                  <th>Patient</th>
                  <th>Contact</th>
                  <th>Birth Date & Age</th>
                  <th>Profile</th>
                  <th>Assigned Doctor</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((p) => {
                  const age = ageFromDob(p.dateOfBirth);
                  const isMine = doctorId !== null && p.doctorId === doctorId;
                  return (
                    <tr key={p.id}>
                      <td>
                        <div className="user-cell">
                          <span className="avatar lg">{initials(`${p.firstName} ${p.lastName}`)}</span>
                          <div>
                            <div className="cell-primary">
                              {p.firstName} {p.lastName}
                            </div>
                            <div className="cell-sub mono">ID #{p.id}</div>
                          </div>
                        </div>
                      </td>
                      <td>
                        <div>{p.email}</div>
                        <div className="cell-sub">{p.phone ?? 'No phone on file'}</div>
                      </td>
                      <td>
                        <div>{p.dateOfBirth}</div>
                        <div className="cell-sub">{age != null ? `${age} yrs` : ''}</div>
                      </td>
                      <td>
                        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                          <span className="blood-pill">{p.bloodGroup}</span>
                          <span className="cell-sub">{p.gender[0] + p.gender.slice(1).toLowerCase()}</span>
                        </div>
                      </td>
                      <td>
                        {p.doctorName ? (
                          <div>
                            <div className="cell-primary">
                              <span>{p.doctorName}</span>
                              {isMine && <span className="you-badge">You</span>}
                            </div>
                            {p.department && <div className="cell-sub">{p.department}</div>}
                          </div>
                        ) : (
                          <span className="status-pill unassigned">Unassigned</span>
                        )}
                      </td>
                      <td>
                        <div className="row-actions">
                          {!isAdmin && p.doctorId === null && (
                            <button
                              type="button"
                              className="btn sm primary"
                              disabled={claimingId === p.id}
                              onClick={() => void claim(p)}
                            >
                              {claimingId === p.id ? 'Claiming…' : 'Claim'}
                            </button>
                          )}
                          {(isAdmin || p.doctorId !== null) && (
                            <button type="button" className="btn sm" onClick={() => setEditing(p)}>
                              Edit
                            </button>
                          )}
                          {isAdmin && (
                            <button
                              type="button"
                              className="btn sm danger"
                              onClick={() => {
                                setDeleteError(null);
                                setDeleting(p);
                              }}
                            >
                              Delete
                            </button>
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

      {(adding || editing) && (
        <Modal
          title={editing ? 'Edit patient record' : 'Register new patient'}
          subtitle={
            editing
              ? `Updating record #${editing.id} for ${editing.firstName} ${editing.lastName}`
              : isAdmin
                ? 'Fill in patient details and optionally assign a primary doctor.'
                : 'Patients you add are automatically assigned to you.'
          }
          onClose={closeForm}
        >
          <PatientForm patient={editing} onSubmit={save} onCancel={closeForm} />
        </Modal>
      )}

      {deleting && (
        <Modal
          title="Delete patient record"
          subtitle="This action permanently removes the patient from active records (an audit log copy is kept)."
          maxWidth={460}
          onClose={() => !deletingBusy && setDeleting(null)}
        >
          <p style={{ marginTop: 0 }}>
            Are you sure you want to delete{' '}
            <strong>
              {deleting.firstName} {deleting.lastName}
            </strong>{' '}
            (<span className="mono">#{deleting.id}</span>)?
          </p>
          {deleteError && <div className="banner error">{deleteError}</div>}
          <div className="actions">
            <button type="button" className="btn" onClick={() => setDeleting(null)} disabled={deletingBusy}>
              Cancel
            </button>
            <button type="button" className="btn danger" onClick={() => void confirmDelete()} disabled={deletingBusy}>
              {deletingBusy ? 'Deleting…' : 'Delete patient'}
            </button>
          </div>
        </Modal>
      )}
    </section>
  );
}
