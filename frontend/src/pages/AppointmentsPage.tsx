import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  APPOINTMENT_STATUSES,
  changeAppointmentStatus,
  createAppointment,
  deleteAppointment,
  listAppointments,
  updateAppointment,
  type Appointment,
  type AppointmentStatus,
  type CreateAppointmentRequest,
} from '../api/appointments';
import { ApiError } from '../api/client';
import { listDoctors, type Doctor } from '../api/doctors';
import { listPatients, type Patient } from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import Modal from '../components/Modal';
import { useToast } from '../components/Toast';

type StatusFilter = 'ALL' | AppointmentStatus;
type ScopeFilter = 'all' | 'mine';

const patientLabel = (p: Patient) => `${p.firstName} ${p.lastName}`;

function toLocalInputValue(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso.slice(0, 16);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function minFutureLocalInput(): string {
  const d = new Date(Date.now() + 60_000);
  const pad = (n: number) => String(n).padStart(2, '0');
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

  const [appointments, setAppointments] = useState<Appointment[]>([]);
  const [patients, setPatients] = useState<Patient[]>([]);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('ALL');
  const [scope, setScope] = useState<ScopeFilter>('all');
  const [booking, setBooking] = useState(false);
  const [editing, setEditing] = useState<Appointment | null>(null);
  const [deleting, setDeleting] = useState<Appointment | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [updatingStatusId, setUpdatingStatusId] = useState<number | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [a, p, d] = await Promise.all([listAppointments(), listPatients(), listDoctors()]);
      setAppointments(a);
      setPatients(p);
      setDoctors(d);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load appointments');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const ownDoctor = isAdmin ? null : doctors.find((d) => d.id === doctorId) ?? null;
  const activeDoctors = useMemo(() => doctors.filter((d) => d.enabled), [doctors]);
  const canBook = patients.length > 0 && (isAdmin ? activeDoctors.length > 0 : ownDoctor !== null);
  const canModify = (a: Appointment) => isAdmin || (doctorId !== null && a.doctorId === doctorId);

  const counts = useMemo(() => {
    const scheduled = appointments.filter((a) => a.status === 'SCHEDULED').length;
    const completed = appointments.filter((a) => a.status === 'COMPLETED').length;
    const rescheduled = appointments.filter((a) => a.status === 'RESCHEDULED').length;
    const cancelled = appointments.filter((a) => a.status === 'CANCELLED').length;
    return { total: appointments.length, scheduled, completed, rescheduled, cancelled };
  }, [appointments]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return [...appointments]
      .filter((a) => {
        if (scope === 'mine' && a.doctorId !== doctorId) return false;
        if (statusFilter !== 'ALL' && a.status !== statusFilter) return false;
        if (!q) return true;
        return [`#${a.id}`, a.patientName, a.doctorName, a.status].some((v) => v.toLowerCase().includes(q));
      })
      .sort((a, b) => new Date(a.appointmentDateTime).getTime() - new Date(b.appointmentDateTime).getTime());
  }, [appointments, search, statusFilter, scope, doctorId]);

  async function onStatusChange(a: Appointment, status: AppointmentStatus) {
    setUpdatingStatusId(a.id);
    try {
      await changeAppointmentStatus(a.id, status);
      toast.success(`Marked ${a.patientName}'s appointment as ${status.toLowerCase()}`);
      await load();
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
      await load();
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
          <button type="button" className="btn" onClick={() => void load()} disabled={loading}>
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
          className={`stat-card ${statusFilter === 'ALL' ? 'active' : ''}`}
          onClick={() => setStatusFilter('ALL')}
        >
          <span className="stat-label">Total bookings</span>
          <span className="stat-value">{counts.total}</span>
          <span className="stat-meta">All clinic appointments</span>
        </button>

        <button
          type="button"
          className={`stat-card ${statusFilter === 'SCHEDULED' ? 'active' : ''}`}
          onClick={() => setStatusFilter('SCHEDULED')}
        >
          <span className="stat-label">Scheduled</span>
          <span className="stat-value accent">{counts.scheduled}</span>
          <span className="stat-meta">{counts.rescheduled} rescheduled</span>
        </button>

        <button
          type="button"
          className={`stat-card ${statusFilter === 'COMPLETED' ? 'active' : ''}`}
          onClick={() => setStatusFilter('COMPLETED')}
        >
          <span className="stat-label">Completed</span>
          <span className="stat-value ok">{counts.completed}</span>
          <span className="stat-meta">Visits finished</span>
        </button>

        <button
          type="button"
          className={`stat-card ${statusFilter === 'CANCELLED' ? 'active' : ''}`}
          onClick={() => setStatusFilter('CANCELLED')}
        >
          <span className="stat-label">Cancelled</span>
          <span className="stat-value">{counts.cancelled}</span>
          <span className="stat-meta">No longer active</span>
        </button>
      </div>

      {!loading && !error && (!patients.length || !doctors.length) && (
        <div className="banner warn">
          <span>At least one patient and one active doctor are required before booking a new appointment.</span>
        </div>
      )}

      {!loading && !error && !isAdmin && patients.length > 0 && doctors.length > 0 && !ownDoctor && (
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
            placeholder="Search patient, doctor, or booking #ID…"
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
          {!isAdmin && doctorId !== null && (
            <>
              <button
                type="button"
                className={`pill-btn ${scope === 'all' ? 'active' : ''}`}
                onClick={() => setScope('all')}
              >
                All clinic
              </button>
              <button
                type="button"
                className={`pill-btn ${scope === 'mine' ? 'active' : ''}`}
                onClick={() => setScope('mine')}
              >
                My schedule
              </button>
            </>
          )}
          {(['ALL', ...APPOINTMENT_STATUSES] as const).map((s) => (
            <button
              key={s}
              type="button"
              className={`pill-btn ${statusFilter === s ? 'active' : ''}`}
              onClick={() => setStatusFilter(s)}
            >
              {s === 'ALL' ? 'All statuses' : s[0] + s.slice(1).toLowerCase()}
            </button>
          ))}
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
        <div className="skeleton-card" aria-label="Loading appointments">
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
        </div>
      )}

      {!loading && !error && filtered.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <rect x="3" y="4" width="18" height="18" rx="2" />
              <path d="M16 2v4M8 2v4M3 10h18" />
            </svg>
          </span>
          <h3>{appointments.length === 0 ? 'No appointments scheduled' : 'No matching appointments'}</h3>
          <p>
            {appointments.length === 0
              ? 'Book an appointment between a patient and a doctor to populate the clinic schedule.'
              : 'Try clearing your search or choosing a different status filter.'}
          </p>
          {appointments.length === 0 && canBook ? (
            <button type="button" className="btn primary" onClick={() => setBooking(true)}>
              + Book first appointment
            </button>
          ) : appointments.length > 0 ? (
            <button
              type="button"
              className="btn"
              onClick={() => {
                setSearch('');
                setStatusFilter('ALL');
                setScope('all');
              }}
            >
              Reset filters
            </button>
          ) : null}
        </div>
      )}

      {!loading && !error && filtered.length > 0 && (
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
                {filtered.map((a) => {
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
            patients={patients}
            doctors={doctors}
            lockedDoctorId={ownDoctor?.id ?? null}
            onCancel={closeForm}
            onSaved={async (mode) => {
              closeForm();
              toast.success(mode === 'edit' ? 'Appointment updated' : 'Appointment booked');
              await load();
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
  patients,
  doctors,
  lockedDoctorId,
  onCancel,
  onSaved,
}: {
  existing: Appointment | null;
  patients: Patient[];
  doctors: Doctor[];
  lockedDoctorId: number | null;
  onCancel: () => void;
  onSaved: (mode: 'create' | 'edit') => Promise<void>;
}) {
  const selectableDoctors = useMemo(() => {
    if (lockedDoctorId !== null) return doctors.filter((d) => d.id === lockedDoctorId);
    return doctors.filter((d) => d.enabled || d.id === existing?.doctorId);
  }, [doctors, lockedDoctorId, existing]);

  const [patientId, setPatientId] = useState<number>(existing?.patientId ?? patients[0]?.id ?? 0);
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
        <label className="field full">
          <span className="field-label">
            Patient<span className="req">*</span>
          </span>
          <select value={patientId} onChange={(e) => setPatientId(Number(e.target.value))}>
            {existing && !patients.some((p) => p.id === existing.patientId) && (
              <option value={existing.patientId}>{existing.patientName}</option>
            )}
            {patients.map((p) => (
              <option key={p.id} value={p.id}>
                {patientLabel(p)} ({p.email})
              </option>
            ))}
          </select>
          {fieldErrors.patientId && <small className="err">{fieldErrors.patientId}</small>}
        </label>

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
