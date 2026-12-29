import { useCallback, useEffect, useRef, useState } from 'react';
import {
  claimPatient,
  createPatient,
  deletePatient,
  listPatients,
  patientStats,
  updatePatient,
  type PageResponse,
  type Patient,
  type PatientFilter,
  type PatientRequest,
  type PatientStats,
} from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import { initials } from '../App';
import Modal from '../components/Modal';
import PatientForm from '../components/PatientForm';
import { useToast } from '../components/Toast';

const PAGE_SIZE = 20;
const SEARCH_DEBOUNCE_MS = 300;

interface Query {
  page: number;
  search: string;
  filter: PatientFilter;
}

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

  const [result, setResult] = useState<PageResponse<Patient> | null>(null);
  const [stats, setStats] = useState<PatientStats | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [searchInput, setSearchInput] = useState('');
  const [query, setQuery] = useState<Query>({ page: 0, search: '', filter: 'all' });
  const [editing, setEditing] = useState<Patient | null>(null);
  const [adding, setAdding] = useState(false);
  const [deleting, setDeleting] = useState<Patient | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [claimingId, setClaimingId] = useState<number | null>(null);

  const latestRequest = useRef(0);

  useEffect(() => {
    const timer = setTimeout(() => {
      const next = searchInput.trim();
      setQuery((q) => (q.search === next ? q : { ...q, search: next, page: 0 }));
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [searchInput]);

  const load = useCallback(async () => {
    const requestId = ++latestRequest.current;
    setLoading(true);
    setError(null);
    try {
      const page = await listPatients({
        page: query.page,
        size: PAGE_SIZE,
        search: query.search,
        filter: query.filter,
      });
      if (requestId !== latestRequest.current) return;
      const lastPage = Math.max(page.totalPages - 1, 0);
      if (page.content.length === 0 && page.page > 0 && page.page !== lastPage) {
        setQuery((q) => ({ ...q, page: lastPage }));
        return;
      }
      setResult(page);
    } catch (e) {
      if (requestId !== latestRequest.current) return;
      setError(e instanceof Error ? e.message : 'Failed to load patients');
    } finally {
      if (requestId === latestRequest.current) setLoading(false);
    }
  }, [query]);

  const loadStats = useCallback(async () => {
    try {
      setStats(await patientStats());
    } catch {
      setStats(null);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    void loadStats();
  }, [loadStats]);

  const reload = useCallback(async () => {
    await Promise.all([load(), loadStats()]);
  }, [load, loadStats]);

  const selectFilter = (filter: PatientFilter) => setQuery((q) => ({ ...q, filter, page: 0 }));
  const goToPage = (page: number) => setQuery((q) => ({ ...q, page }));

  const resetFilters = () => {
    setSearchInput('');
    setQuery({ page: 0, search: '', filter: 'all' });
  };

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
    await reload();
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
      await reload();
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
    await reload();
  }

  const closeForm = () => {
    setAdding(false);
    setEditing(null);
  };

  const rows = result?.content ?? [];
  const narrowed = query.search !== '' || query.filter !== 'all';
  const noPatientsAtAll = stats ? stats.total === 0 : !narrowed;
  const count = (n: number | undefined) => (n === undefined ? '…' : n);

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
          <button type="button" className="btn" onClick={() => void reload()} disabled={loading}>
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
          className={`stat-card ${query.filter === 'all' ? 'active' : ''}`}
          onClick={() => selectFilter('all')}
        >
          <span className="stat-label">Visible patients</span>
          <span className="stat-value">{count(stats?.total)}</span>
          <span className="stat-meta">{isAdmin ? 'Across entire clinic' : 'Assigned to you + unassigned'}</span>
        </button>

        {!isAdmin && doctorId !== null ? (
          <button
            type="button"
            className={`stat-card ${query.filter === 'mine' ? 'active' : ''}`}
            onClick={() => selectFilter('mine')}
          >
            <span className="stat-label">My patients</span>
            <span className="stat-value accent">{count(stats?.mine)}</span>
            <span className="stat-meta">Currently under your care</span>
          </button>
        ) : (
          <button
            type="button"
            className={`stat-card ${query.filter === 'assigned' ? 'active' : ''}`}
            onClick={() => selectFilter('assigned')}
          >
            <span className="stat-label">Assigned</span>
            <span className="stat-value ok">{count(stats?.assigned)}</span>
            <span className="stat-meta">Matched with a primary doctor</span>
          </button>
        )}

        <button
          type="button"
          className={`stat-card ${query.filter === 'unassigned' ? 'active' : ''}`}
          onClick={() => selectFilter('unassigned')}
        >
          <span className="stat-label">Unassigned</span>
          <span className={`stat-value ${stats && stats.unassigned > 0 ? 'warn' : ''}`}>
            {count(stats?.unassigned)}
          </span>
          <span className="stat-meta">
            {stats && stats.unassigned > 0 ? 'Awaiting doctor assignment' : 'All patients assigned'}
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
            placeholder="Search name, email, phone, doctor, department…"
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
          />
          {searchInput && (
            <button type="button" className="search-clear" aria-label="Clear search" onClick={() => setSearchInput('')}>
              ×
            </button>
          )}
        </div>

        <div className="filter-group">
          <button
            type="button"
            className={`pill-btn ${query.filter === 'all' ? 'active' : ''}`}
            onClick={() => selectFilter('all')}
          >
            All ({count(stats?.total)})
          </button>
          {!isAdmin && doctorId !== null && (
            <button
              type="button"
              className={`pill-btn ${query.filter === 'mine' ? 'active' : ''}`}
              onClick={() => selectFilter('mine')}
            >
              My patients ({count(stats?.mine)})
            </button>
          )}
          {isAdmin && (
            <button
              type="button"
              className={`pill-btn ${query.filter === 'assigned' ? 'active' : ''}`}
              onClick={() => selectFilter('assigned')}
            >
              Assigned ({count(stats?.assigned)})
            </button>
          )}
          <button
            type="button"
            className={`pill-btn ${query.filter === 'unassigned' ? 'active' : ''}`}
            onClick={() => selectFilter('unassigned')}
          >
            Unassigned ({count(stats?.unassigned)})
          </button>
        </div>
      </div>

      {error && (
        <div className="banner error" role="alert">
          <span>{error}</span>
          <button type="button" className="btn sm" onClick={() => void reload()}>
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

      {!loading && !error && rows.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" />
              <circle cx="9" cy="7" r="4" />
            </svg>
          </span>
          <h3>{noPatientsAtAll ? 'No patient records yet' : 'No patients match this search'}</h3>
          <p>
            {noPatientsAtAll
              ? 'Register your first patient to start tracking care and booking appointments.'
              : query.search
                ? `No patient visible to you matches “${query.search}” with the current filter. Other patients exist — only this search came back empty.`
                : 'No patient visible to you matches the current filter. Other patients exist — only this filter came back empty.'}
          </p>
          {noPatientsAtAll ? (
            <button type="button" className="btn primary" onClick={() => setAdding(true)}>
              + Add first patient
            </button>
          ) : (
            <button type="button" className="btn" onClick={resetFilters}>
              Reset filters
            </button>
          )}
        </div>
      )}

      {!loading && !error && rows.length > 0 && (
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
                {rows.map((p) => {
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

      {!error && result && result.totalElements > 0 && (
        <div className="pager">
          <span className="pager-info">
            Page {result.page + 1} of {Math.max(result.totalPages, 1)} ·{' '}
            {result.totalElements === 1 ? '1 patient' : `${result.totalElements} patients`}
            {narrowed ? ' matching' : ''}
          </span>
          <div className="pager-actions">
            <button
              type="button"
              className="btn sm"
              disabled={loading || result.first}
              onClick={() => goToPage(result.page - 1)}
            >
              ← Previous
            </button>
            <button
              type="button"
              className="btn sm"
              disabled={loading || result.last}
              onClick={() => goToPage(result.page + 1)}
            >
              Next →
            </button>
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
