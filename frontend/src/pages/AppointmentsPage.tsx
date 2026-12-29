import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import {
  APPOINTMENT_STATUSES,
  appointmentStats,
  changeAppointmentStatus,
  createAppointment,
  deleteAppointment,
  listAppointments,
  updateAppointment,
  type Appointment,
  type AppointmentStats,
  type AppointmentStatus,
  type CreateAppointmentRequest,
  type PageResponse,
} from '../api/appointments';
import { ApiError } from '../api/client';
import { listDoctors, type Doctor } from '../api/doctors';
import { patientStats } from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import Modal from '../components/Modal';
import PatientPicker from '../components/PatientPicker';
import { useToast } from '../components/Toast';

const PAGE_SIZE = 20;
const SEARCH_DEBOUNCE_MS = 300;
const NEWEST_FIRST = 'appointmentDateTime,desc';
const OLDEST_FIRST = 'appointmentDateTime,asc';

type StatusFilter = 'ALL' | AppointmentStatus;
type ScopeFilter = 'all' | 'mine';

const DATE_PRESETS = [
  { id: 'upcoming', label: 'Upcoming' },
  { id: 'today', label: 'Today' },
  { id: 'week', label: 'Next 7 days' },
  { id: 'past', label: 'Past' },
  { id: 'all', label: 'All dates' },
] as const;

type DatePreset = (typeof DATE_PRESETS)[number]['id'];
type DateWindow = DatePreset | 'custom';

interface Query {
  page: number;
  search: string;
  status: StatusFilter;
  scope: ScopeFilter;
  window: DateWindow;
  fromDay: string;
  toDay: string;
}

interface DateRange {
  from?: string;
  to?: string;
  sort?: string;
}

const INITIAL_QUERY: Query = {
  page: 0,
  search: '',
  status: 'ALL',
  scope: 'all',
  window: 'upcoming',
  fromDay: '',
  toDay: '',
};

const pad = (n: number) => String(n).padStart(2, '0');

function isoDay(d: Date): string {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

function dayStart(day: string): string {
  return `${day}T00:00:00`;
}

function shiftDay(day: string, days: number): string {
  const d = new Date(dayStart(day));
  d.setDate(d.getDate() + days);
  return isoDay(d);
}

function nowLocalIso(): string {
  const d = new Date();
  return `${isoDay(d)}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

function longDay(day: string): string {
  const d = new Date(dayStart(day));
  if (Number.isNaN(d.getTime())) return day;
  return d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

function rangeFor(window: DateWindow, fromDay: string, toDay: string): DateRange {
  const today = isoDay(new Date());
  switch (window) {
    case 'upcoming':
      return {};
    case 'today':
      return { from: dayStart(today), to: dayStart(shiftDay(today, 1)) };
    case 'week':
      return { from: dayStart(today), to: dayStart(shiftDay(today, 7)) };
    case 'past':
      return { to: nowLocalIso(), sort: NEWEST_FIRST };
    case 'all':
      return { sort: OLDEST_FIRST };
    case 'custom': {
      const from = fromDay ? dayStart(fromDay) : undefined;
      const to = toDay ? dayStart(shiftDay(toDay, 1)) : undefined;
      return { from, to, sort: from ? undefined : OLDEST_FIRST };
    }
  }
}

function windowLabel(window: DateWindow, fromDay: string, toDay: string): string {
  const today = isoDay(new Date());
  switch (window) {
    case 'upcoming':
      return `Showing appointments from ${longDay(today)} onward — anything earlier is hidden.`;
    case 'today':
      return `Showing appointments on ${longDay(today)}.`;
    case 'week':
      return `Showing appointments from ${longDay(today)} to ${longDay(shiftDay(today, 6))}.`;
    case 'past':
      return 'Showing appointments before now, most recent first.';
    case 'all':
      return 'Showing every appointment, oldest first.';
    case 'custom':
      if (fromDay && toDay) {
        return `Showing appointments from ${longDay(fromDay)} to ${longDay(toDay)}, both days included.`;
      }
      if (fromDay) return `Showing appointments from ${longDay(fromDay)} onward.`;
      if (toDay) return `Showing appointments up to and including ${longDay(toDay)}.`;
      return 'Showing every appointment, oldest first.';
  }
}

function toLocalInputValue(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso.slice(0, 16);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function minFutureLocalInput(): string {
  const d = new Date(Date.now() + 60_000);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function relativeDayLabel(iso: string): string {
  const target = new Date(iso);
  if (Number.isNaN(target.getTime())) return '';
  const now = new Date();
  const startToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startTarget = new Date(target.getFullYear(), target.getMonth(), target.getDate()).getTime();
  const diffDays = Math.round((startTarget - startToday) / 86_400_000);
  if (diffDays === 0) return 'Today';
  if (diffDays === 1) return 'Tomorrow';
  if (diffDays === -1) return 'Yesterday';
  if (diffDays > 1) return `In ${diffDays} days`;
  return `${Math.abs(diffDays)} days ago`;
}

export default function AppointmentsPage() {
  const { isAdmin, doctorId } = useAuth();
  const toast = useToast();

  const [result, setResult] = useState<PageResponse<Appointment> | null>(null);
  const [stats, setStats] = useState<AppointmentStats | null>(null);
  const [patientTotal, setPatientTotal] = useState(0);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [searchInput, setSearchInput] = useState('');
  const [query, setQuery] = useState<Query>(INITIAL_QUERY);
  const [booking, setBooking] = useState(false);
  const [editing, setEditing] = useState<Appointment | null>(null);
  const [deleting, setDeleting] = useState<Appointment | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [updatingStatusId, setUpdatingStatusId] = useState<number | null>(null);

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
      const range = rangeFor(query.window, query.fromDay, query.toDay);
      const page = await listAppointments({
        page: query.page,
        size: PAGE_SIZE,
        search: query.search,
        status: query.status === 'ALL' ? undefined : query.status,
        doctorId: query.scope === 'mine' && doctorId !== null ? doctorId : undefined,
        ...range,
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
      setError(e instanceof Error ? e.message : 'Failed to load appointments');
    } finally {
      if (requestId === latestRequest.current) setLoading(false);
    }
  }, [query, doctorId]);

  const loadStats = useCallback(async () => {
    try {
      const [s, d, p] = await Promise.all([appointmentStats(), listDoctors(), patientStats()]);
      setStats(s);
      setDoctors(d);
      setPatientTotal(p.total);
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

  const selectStatus = (status: StatusFilter) => setQuery((q) => ({ ...q, status, page: 0 }));
  const selectScope = (scope: ScopeFilter) => setQuery((q) => ({ ...q, scope, page: 0 }));
  const selectPreset = (window: DatePreset) =>
    setQuery((q) => ({ ...q, window, fromDay: '', toDay: '', page: 0 }));
  const selectFromDay = (fromDay: string) =>
    setQuery((q) => ({ ...q, fromDay, window: fromDay || q.toDay ? 'custom' : 'upcoming', page: 0 }));
  const selectToDay = (toDay: string) =>
    setQuery((q) => ({ ...q, toDay, window: q.fromDay || toDay ? 'custom' : 'upcoming', page: 0 }));
  const goToPage = (page: number) => setQuery((q) => ({ ...q, page }));

  const resetFilters = () => {
    setSearchInput('');
    setQuery(INITIAL_QUERY);
  };

  const ownDoctor = isAdmin ? null : doctors.find((d) => d.id === doctorId) ?? null;
  const activeDoctors = useMemo(() => doctors.filter((d) => d.enabled), [doctors]);
  const canBook = patientTotal > 0 && (isAdmin ? activeDoctors.length > 0 : ownDoctor !== null);
  const canModify = (a: Appointment) => isAdmin || (doctorId !== null && a.doctorId === doctorId);

  async function onStatusChange(a: Appointment, status: AppointmentStatus) {
    setUpdatingStatusId(a.id);
    try {
      await changeAppointmentStatus(a.id, status);
      toast.success(`Marked ${a.patientName}'s appointment as ${status.toLowerCase()}`);
      await reload();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'Could not change appointment status');
    } finally {
      setUpdatingStatusId(null);
    }
  }

  async function confirmDelete() {
    if (!deleting) return;
    setDeletingBusy(true);
    try {
      await deleteAppointment(deleting.id);
      toast.success(`Deleted appointment #${deleting.id}`);
      setDeleting(null);
      await reload();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'Could not delete the appointment');
    } finally {
      setDeletingBusy(false);
    }
  }

  const closeForm = () => {
    setBooking(false);
    setEditing(null);
  };

  const rows = result?.content ?? [];
  const narrowed = query.search !== '' || query.status !== 'ALL' || query.scope !== 'all';
  const windowed = !(query.window === 'all' || (query.window === 'custom' && !query.fromDay && !query.toDay));
  const noAppointmentsAtAll = stats ? stats.total === 0 : !narrowed && !windowed;
  const count = (n: number | undefined) => (n === undefined ? '…' : n);
  const activeWindowLabel = windowLabel(query.window, query.fromDay, query.toDay);

  let emptyTitle: string;
  let emptyBody: string;
  if (noAppointmentsAtAll) {
    emptyTitle = 'No appointments scheduled';
    emptyBody = 'Book an appointment between a patient and a doctor to populate the clinic schedule.';
  } else if (narrowed) {
    emptyTitle = 'No matching appointments';
    const where = windowed ? ' inside this date window' : '';
    emptyBody = query.search
      ? `No appointment matches “${query.search}” with the current status and scope${where}. Other appointments exist — only this search came back empty.`
      : `No appointment matches the current status and scope${where}. Other appointments exist — only this filter came back empty.`;
  } else {
    emptyTitle = 'No appointments in this date window';
    emptyBody = `${activeWindowLabel} Other appointments exist outside this window — widen the date range to see them.`;
  }

  return (
    <section>
      <div className="page-header">
        <div>
          <h2 className="page-title">Appointments</h2>
          <p className="page-subtitle">
            {isAdmin
              ? 'View and coordinate clinic-wide appointments across all patients and doctors.'
              : 'View the shared clinic schedule and manage appointments booked with you.'}
          </p>
        </div>
        <div className="header-actions">
          <button type="button" className="btn" onClick={() => void reload()} disabled={loading}>
            ↻ Refresh
          </button>
          <button type="button" className="btn primary" onClick={() => setBooking(true)} disabled={loading || !canBook}>
            + Book appointment
          </button>
        </div>
      </div>

      <div className="stats-grid">
        <button
          type="button"
          className={`stat-card ${query.status === 'ALL' ? 'active' : ''}`}
          onClick={() => selectStatus('ALL')}
        >
          <span className="stat-label">Total bookings</span>
          <span className="stat-value">{count(stats?.total)}</span>
          <span className="stat-meta">All clinic appointments</span>
        </button>

        <button
          type="button"
          className={`stat-card ${query.status === 'SCHEDULED' ? 'active' : ''}`}
          onClick={() => selectStatus('SCHEDULED')}
        >
          <span className="stat-label">Scheduled</span>
          <span className="stat-value accent">{count(stats?.scheduled)}</span>
          <span className="stat-meta">{count(stats?.rescheduled)} rescheduled</span>
        </button>

        <button
          type="button"
          className={`stat-card ${query.status === 'COMPLETED' ? 'active' : ''}`}
          onClick={() => selectStatus('COMPLETED')}
        >
          <span className="stat-label">Completed</span>
          <span className="stat-value ok">{count(stats?.completed)}</span>
          <span className="stat-meta">Visits finished</span>
        </button>

        <button
          type="button"
          className={`stat-card ${query.status === 'CANCELLED' ? 'active' : ''}`}
          onClick={() => selectStatus('CANCELLED')}
        >
          <span className="stat-label">Cancelled</span>
          <span className="stat-value">{count(stats?.cancelled)}</span>
          <span className="stat-meta">No longer active</span>
        </button>
      </div>

      {!loading && !error && (patientTotal === 0 || !doctors.length) && (
        <div className="banner warn">
          <span>At least one patient and one active doctor are required before booking a new appointment.</span>
        </div>
      )}

      {!loading && !error && !isAdmin && patientTotal > 0 && doctors.length > 0 && !ownDoctor && (
        <div className="banner info">
          <span>Your account has no linked doctor profile yet, so you have read-only access to the schedule.</span>
        </div>
      )}

      <div className="toolbar">
        <div className="search-box">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
            <circle cx="11" cy="11" r="8" />
            <path d="m21 21-4.35-4.35" />
          </svg>
          <input
            type="search"
            placeholder="Search patient or doctor name…"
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
          {!isAdmin && doctorId !== null && (
            <>
              <button
                type="button"
                className={`pill-btn ${query.scope === 'all' ? 'active' : ''}`}
                onClick={() => selectScope('all')}
              >
                All clinic
              </button>
              <button
                type="button"
                className={`pill-btn ${query.scope === 'mine' ? 'active' : ''}`}
                onClick={() => selectScope('mine')}
              >
                My schedule
              </button>
            </>
          )}
          {(['ALL', ...APPOINTMENT_STATUSES] as const).map((s) => (
            <button
              key={s}
              type="button"
              className={`pill-btn ${query.status === s ? 'active' : ''}`}
              onClick={() => selectStatus(s)}
            >
              {s === 'ALL' ? 'All statuses' : s[0] + s.slice(1).toLowerCase()}
            </button>
          ))}
        </div>
      </div>

      <div className="toolbar range-bar">
        <div className="filter-group">
          {DATE_PRESETS.map((p) => (
            <button
              key={p.id}
              type="button"
              className={`pill-btn ${query.window === p.id ? 'active' : ''}`}
              onClick={() => selectPreset(p.id)}
            >
              {p.label}
            </button>
          ))}
        </div>

        <div className="range-inputs">
          <label className="range-field">
            <span>From</span>
            <input
              type="date"
              value={query.fromDay}
              max={query.toDay || undefined}
              onChange={(e) => selectFromDay(e.target.value)}
            />
          </label>
          <label className="range-field">
            <span>To</span>
            <input
              type="date"
              value={query.toDay}
              min={query.fromDay || undefined}
              onChange={(e) => selectToDay(e.target.value)}
            />
          </label>
        </div>
      </div>

      <p className="range-note">{activeWindowLabel}</p>

      {error && (
        <div className="banner error" role="alert">
          <span>{error}</span>
          <button type="button" className="btn sm" onClick={() => void reload()}>
            Retry
          </button>
        </div>
      )}

      {loading && (
        <div className="skeleton-card" aria-label="Loading appointments">
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
        </div>
      )}

      {!loading && !error && rows.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <rect x="3" y="4" width="18" height="18" rx="2" />
              <path d="M16 2v4M8 2v4M3 10h18" />
            </svg>
          </span>
          <h3>{emptyTitle}</h3>
          <p>{emptyBody}</p>
          {noAppointmentsAtAll && canBook && (
            <button type="button" className="btn primary" onClick={() => setBooking(true)}>
              + Book first appointment
            </button>
          )}
          {!noAppointmentsAtAll && (
            <div className="empty-actions">
              {narrowed && (
                <button type="button" className="btn" onClick={resetFilters}>
                  Reset filters
                </button>
              )}
              {windowed && (
                <button type="button" className="btn" onClick={() => selectPreset('all')}>
                  Show all dates
                </button>
              )}
            </div>
          )}
        </div>
      )}

      {!loading && !error && rows.length > 0 && (
        <div className="table-card">
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Date & Time</th>
                  <th>Patient</th>
                  <th>Doctor</th>
                  <th>Status</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {rows.map((a) => {
                  const modifiable = canModify(a);
                  const isMine = doctorId !== null && a.doctorId === doctorId;
                  const dt = new Date(a.appointmentDateTime);
                  const statusClass = a.status.toLowerCase();
                  return (
                    <tr key={a.id}>
                      <td>
                        <div className="cell-primary">
                          {dt.toLocaleDateString(undefined, {
                            weekday: 'short',
                            month: 'short',
                            day: 'numeric',
                            year: 'numeric',
                          })}
                          {' · '}
                          {dt.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' })}
                        </div>
                        <div className="cell-sub">
                          {relativeDayLabel(a.appointmentDateTime)} · <span className="mono">#{a.id}</span>
                        </div>
                      </td>
                      <td>
                        <div className="cell-primary">{a.patientName}</div>
                        <div className="cell-sub mono">Patient #{a.patientId}</div>
                      </td>
                      <td>
                        <div className="cell-primary">
                          <span>{a.doctorName}</span>
                          {isMine && <span className="you-badge">You</span>}
                        </div>
                        <div className="cell-sub mono">Doctor #{a.doctorId}</div>
                      </td>
                      <td>
                        {modifiable ? (
                          <select
                            aria-label={`Change status for appointment ${a.id}`}
                            className={`status-select ${statusClass}`}
                            value={a.status}
                            disabled={updatingStatusId === a.id}
                            onChange={(e) => void onStatusChange(a, e.target.value as AppointmentStatus)}
                          >
                            {APPOINTMENT_STATUSES.map((s) => (
                              <option key={s} value={s}>
                                {s[0] + s.slice(1).toLowerCase()}
                              </option>
                            ))}
                          </select>
                        ) : (
                          <span
                            className={`status-pill ${statusClass}`}
                            title="Only this appointment's doctor or an admin can change its status"
                          >
                            {a.status[0] + a.status.slice(1).toLowerCase()}
                          </span>
                        )}
                      </td>
                      <td>
                        <div className="row-actions">
                          {modifiable && (
                            <button type="button" className="btn sm" onClick={() => setEditing(a)}>
                              Reschedule
                            </button>
                          )}
                          {isAdmin && (
                            <button type="button" className="btn sm danger" onClick={() => setDeleting(a)}>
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
            {result.totalElements === 1 ? '1 appointment' : `${result.totalElements} appointments`}
            {narrowed ? ' matching' : windowed ? ' in this date window' : ''}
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

      {(booking || editing) && (
        <Modal
          title={editing ? 'Reschedule / edit appointment' : 'Book appointment'}
          subtitle={
            editing
              ? `Updating appointment #${editing.id} (${editing.patientName})`
              : 'Patient and doctor names are verified via patient-service and snapshotted at booking time.'
          }
          maxWidth={500}
          onClose={closeForm}
        >
          <AppointmentForm
            existing={editing}
            doctors={doctors}
            lockedDoctorId={ownDoctor?.id ?? null}
            onCancel={closeForm}
            onSaved={async (mode) => {
              closeForm();
              toast.success(mode === 'edit' ? 'Appointment updated' : 'Appointment booked');
              await reload();
            }}
          />
        </Modal>
      )}

      {deleting && (
        <Modal
          title="Delete appointment"
          subtitle="Only administrators can permanently remove an appointment record."
          maxWidth={460}
          onClose={() => !deletingBusy && setDeleting(null)}
        >
          <p style={{ marginTop: 0 }}>
            Delete appointment <span className="mono">#{deleting.id}</span> for <strong>{deleting.patientName}</strong>{' '}
            with <strong>{deleting.doctorName}</strong>?
          </p>
          <div className="actions">
            <button type="button" className="btn" onClick={() => setDeleting(null)} disabled={deletingBusy}>
              Cancel
            </button>
            <button type="button" className="btn danger" onClick={() => void confirmDelete()} disabled={deletingBusy}>
              {deletingBusy ? 'Deleting…' : 'Delete appointment'}
            </button>
          </div>
        </Modal>
      )}
    </section>
  );
}

function AppointmentForm({
  existing,
  doctors,
  lockedDoctorId,
  onCancel,
  onSaved,
}: {
  existing: Appointment | null;
  doctors: Doctor[];
  lockedDoctorId: number | null;
  onCancel: () => void;
  onSaved: (mode: 'create' | 'edit') => Promise<void>;
}) {
  const selectableDoctors = useMemo(() => {
    if (lockedDoctorId !== null) return doctors.filter((d) => d.id === lockedDoctorId);
    return doctors.filter((d) => d.enabled || d.id === existing?.doctorId);
  }, [doctors, lockedDoctorId, existing]);

  const [patientId, setPatientId] = useState<number>(existing?.patientId ?? 0);
  const [patientName, setPatientName] = useState<string>(existing?.patientName ?? '');
  const [doctorId, setDoctorId] = useState<number>(
    existing?.doctorId ?? lockedDoctorId ?? selectableDoctors[0]?.id ?? 0,
  );
  const [when, setWhen] = useState<string>(existing ? toLocalInputValue(existing.appointmentDateTime) : '');
  const [saving, setSaving] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setFieldErrors({});
    setFormError(null);

    if (!patientId || !doctorId || !when) {
      setFormError('Please select a patient, a doctor, and a date and time.');
      return;
    }
    if (new Date(when).getTime() <= Date.now()) {
      setFieldErrors({ appointmentDateTime: 'Appointment date and time must be in the future' });
      return;
    }

    const payload: CreateAppointmentRequest = {
      patientId,
      doctorId,
      appointmentDateTime: when.length === 16 ? `${when}:00` : when,
    };

    setSaving(true);
    try {
      if (existing) {
        await updateAppointment(existing.id, payload);
        await onSaved('edit');
      } else {
        await createAppointment(payload);
        await onSaved('create');
      }
    } catch (err) {
      if (err instanceof ApiError) {
        setFieldErrors(err.fieldErrors);
        setFormError(err.message);
      } else {
        setFormError(err instanceof Error ? err.message : 'Could not save appointment');
      }
      setSaving(false);
    }
  }

  return (
    <form onSubmit={(e) => void submit(e)} noValidate>
      {formError && (
        <div className="banner error" role="alert">
          <span>{formError}</span>
        </div>
      )}

      <div className="grid">
        <div className="field full">
          <span className="field-label">
            Patient<span className="req">*</span>
          </span>
          <PatientPicker
            selectedId={patientId}
            selectedName={patientName}
            disabled={saving}
            onSelect={(id, name) => {
              setPatientId(id);
              setPatientName(name);
            }}
            onClear={() => {
              setPatientId(0);
              setPatientName('');
            }}
          />
          {fieldErrors.patientId && <small className="err">{fieldErrors.patientId}</small>}
        </div>

        <label className="field full">
          <span className="field-label">
            Doctor<span className="req">*</span>
          </span>
          <select
            value={doctorId}
            disabled={lockedDoctorId !== null}
            onChange={(e) => setDoctorId(Number(e.target.value))}
          >
            {selectableDoctors.map((d) => (
              <option key={d.id} value={d.id}>
                {d.fullName} — {d.specialization}
              </option>
            ))}
          </select>
          {lockedDoctorId !== null && (
            <span className="field-hint">Doctors can book and reschedule appointments for themselves.</span>
          )}
          {fieldErrors.doctorId && <small className="err">{fieldErrors.doctorId}</small>}
        </label>

        <label className="field full">
          <span className="field-label">
            Date and time<span className="req">*</span>
          </span>
          <input
            type="datetime-local"
            min={minFutureLocalInput()}
            value={when}
            onChange={(e) => setWhen(e.target.value)}
            required
          />
          {fieldErrors.appointmentDateTime && <small className="err">{fieldErrors.appointmentDateTime}</small>}
        </label>
      </div>

      <div className="actions">
        <button type="button" className="btn" onClick={onCancel} disabled={saving}>
          Cancel
        </button>
        <button type="submit" className="btn primary" disabled={saving}>
          {saving ? 'Saving…' : existing ? 'Save changes' : 'Book appointment'}
        </button>
      </div>
    </form>
  );
}
