import { useCallback, useEffect, useState } from 'react';
import {
  APPOINTMENT_STATUSES,
  changeAppointmentStatus,
  createAppointment,
  deleteAppointment,
  listAppointments,
  type Appointment,
  type AppointmentStatus,
} from '../api/appointments';
import { listDoctors, type Doctor } from '../api/doctors';
import { listPatients, type Patient } from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import Modal from '../components/Modal';

const patientLabel = (p: Patient) => `${p.firstName} ${p.lastName}`;

export default function AppointmentsPage() {
  const { isAdmin, doctorId } = useAuth();

  const [appointments, setAppointments] = useState<Appointment[]>([]);
  const [patients, setPatients] = useState<Patient[]>([]);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [booking, setBooking] = useState(false);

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

  async function onStatusChange(a: Appointment, status: AppointmentStatus) {
    setActionError(null);
    try {
      await changeAppointmentStatus(a.id, status);
      await load();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not change the status');
    }
  }

  async function onDelete(a: Appointment) {
    if (!window.confirm(`Delete the appointment for ${a.patientName}?`)) return;
    setActionError(null);
    try {
      await deleteAppointment(a.id);
      await load();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not delete the appointment');
    }
  }

  if (loading) return <p>Loading…</p>;
  if (error) return <p className="error">{error}</p>;

  const ownDoctor = isAdmin ? null : doctors.find((d) => d.id === doctorId) ?? null;
  const canBook = patients.length > 0 && doctors.length > 0 && (isAdmin || ownDoctor !== null);
  const canModify = (a: Appointment) => isAdmin || (doctorId !== null && a.doctorId === doctorId);

  return (
    <section>
      <div className="toolbar">
        <h2>Appointments</h2>
        <button className="btn primary" onClick={() => setBooking(true)} disabled={!canBook}>
          Book appointment
        </button>
      </div>

      {!patients.length || !doctors.length ? (
        <p className="error">You need at least one patient and one doctor before booking.</p>
      ) : null}
      {!isAdmin && patients.length > 0 && doctors.length > 0 && !ownDoctor ? (
        <p className="error">Your account has no doctor profile, so you can only view appointments.</p>
      ) : null}
      {actionError && <p className="error">{actionError}</p>}

      <table>
        <thead>
          <tr>
            <th>When</th>
            <th>Patient</th>
            <th>Doctor</th>
            <th>Status</th>
            {isAdmin && <th />}
          </tr>
        </thead>
        <tbody>
          {appointments.length === 0 && (
            <tr>
              <td colSpan={isAdmin ? 5 : 4}>No appointments yet.</td>
            </tr>
          )}
          {appointments.map((a) => (
            <tr key={a.id}>
              <td>{new Date(a.appointmentDateTime).toLocaleString()}</td>
              <td>{a.patientName}</td>
              <td>{a.doctorName}</td>
              <td>
                <select
                  value={a.status}
                  disabled={!canModify(a)}
                  title={canModify(a) ? undefined : 'Only this appointment’s doctor or an admin can change its status'}
                  onChange={(e) => void onStatusChange(a, e.target.value as AppointmentStatus)}
                >
                  {APPOINTMENT_STATUSES.map((s) => (
                    <option key={s} value={s}>
                      {s}
                    </option>
                  ))}
                </select>
              </td>
              {isAdmin && (
                <td>
                  <button className="btn danger" onClick={() => void onDelete(a)}>
                    Delete
                  </button>
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>

      {booking && (
        <Modal onClose={() => setBooking(false)}>
          <h3>Book appointment</h3>
          <BookingForm
            patients={patients}
            doctors={doctors}
            lockedDoctorId={ownDoctor?.id ?? null}
            onCancel={() => setBooking(false)}
            onSaved={async () => {
              setBooking(false);
              await load();
            }}
          />
        </Modal>
      )}
    </section>
  );
}

function BookingForm({
  patients,
  doctors,
  lockedDoctorId,
  onCancel,
  onSaved,
}: {
  patients: Patient[];
  doctors: Doctor[];
  lockedDoctorId: number | null;
  onCancel: () => void;
  onSaved: () => Promise<void>;
}) {
  const [patientId, setPatientId] = useState(patients[0]?.id ?? 0);
  const [doctorId, setDoctorId] = useState(lockedDoctorId ?? doctors[0]?.id ?? 0);
  const [when, setWhen] = useState('');
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    const patient = patients.find((p) => p.id === patientId);
    const doctor = doctors.find((d) => d.id === doctorId);
    if (!patient || !doctor || !when) {
      setFormError('Pick a patient, a doctor and a date and time.');
      return;
    }
    setSaving(true);
    setFormError(null);
    try {
      await createAppointment({
        patientId: patient.id,
        doctorId: doctor.id,
        patientName: patientLabel(patient),
        doctorName: doctor.fullName,
        appointmentDateTime: when.length === 16 ? `${when}:00` : when,
      });
      await onSaved();
    } catch (e) {
      setFormError(e instanceof Error ? e.message : 'Could not book the appointment');
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={(e) => void submit(e)}>
      {formError && <p className="error">{formError}</p>}

      <label>
        Patient
        <select value={patientId} onChange={(e) => setPatientId(Number(e.target.value))}>
          {patients.map((p) => (
            <option key={p.id} value={p.id}>
              {patientLabel(p)}
            </option>
          ))}
        </select>
      </label>

      <label>
        Doctor
        <select
          value={doctorId}
          disabled={lockedDoctorId !== null}
          onChange={(e) => setDoctorId(Number(e.target.value))}
        >
          {(lockedDoctorId === null ? doctors : doctors.filter((d) => d.id === lockedDoctorId)).map((d) => (
            <option key={d.id} value={d.id}>
              {d.fullName}
            </option>
          ))}
        </select>
      </label>

      <label>
        Date and time
        <input type="datetime-local" value={when} onChange={(e) => setWhen(e.target.value)} required />
      </label>

      <div className="form-actions">
        <button type="button" className="btn" onClick={onCancel} disabled={saving}>
          Cancel
        </button>
        <button type="submit" className="btn primary" disabled={saving}>
          {saving ? 'Booking…' : 'Book'}
        </button>
      </div>
    </form>
  );
}
