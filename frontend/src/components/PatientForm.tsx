import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '../api/client';
import { listDoctors, type Doctor } from '../api/doctors';
import { useAuth } from '../auth/AuthContext';
import { BLOOD_GROUPS, GENDERS, type Patient, type PatientRequest } from '../api/patients';

type Fields = Record<Exclude<keyof PatientRequest, 'doctorId'>, string>;

function validate(f: Fields): Record<string, string> {
  const e: Record<string, string> = {};
  if (!f.firstName.trim()) e.firstName = 'First name is required';
  else if (f.firstName.length > 100) e.firstName = 'Must be at most 100 characters';
  if (!f.lastName.trim()) e.lastName = 'Last name is required';
  else if (f.lastName.length > 100) e.lastName = 'Must be at most 100 characters';
  if (!f.email.trim()) e.email = 'Email is required';
  else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(f.email.trim())) e.email = 'Email format is invalid';
  if (f.phone && !/^\d{10}$/.test(f.phone)) e.phone = 'Phone must be exactly 10 digits';
  if (!f.dateOfBirth) e.dateOfBirth = 'Date of birth is required';
  else if (f.dateOfBirth >= new Date().toISOString().slice(0, 10)) e.dateOfBirth = 'Date of birth must be in the past';
  if (!f.gender) e.gender = 'Gender is required';
  if (!f.bloodGroup) e.bloodGroup = 'Blood group is required';
  return e;
}

interface Props {
  patient: Patient | null;
  onSubmit: (p: PatientRequest) => Promise<void>;
  onCancel: () => void;
}

export default function PatientForm({ patient, onSubmit, onCancel }: Props) {
  const [f, setF] = useState<Fields>({
    firstName: patient?.firstName ?? '',
    lastName: patient?.lastName ?? '',
    email: patient?.email ?? '',
    phone: patient?.phone ?? '',
    dateOfBirth: patient?.dateOfBirth ?? '',
    gender: patient?.gender ?? '',
    bloodGroup: patient?.bloodGroup ?? '',
  });
  // Doctor is held as a string because <select> values are strings; '' means Unassigned.
  // Prefilled from the patient so an admin editing other fields does not unassign them.
  const { isAdmin } = useAuth();
  const [doctorId, setDoctorId] = useState<string>(patient?.doctorId != null ? String(patient.doctorId) : '');
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [doctorsError, setDoctorsError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!isAdmin) return;
    listDoctors()
      .then(setDoctors)
      .catch((e) => setDoctorsError(e instanceof Error ? e.message : 'Failed to load doctors'));
  }, [isAdmin]);

  const set = (k: keyof Fields) => (ev: { target: { value: string } }) => setF({ ...f, [k]: ev.target.value });

  async function submit(ev: FormEvent) {
    ev.preventDefault();
    setServerError(null);
    const v = validate(f);
    setErrors(v);
    if (Object.keys(v).length) return;
    setSaving(true);
    try {
      await onSubmit({
        ...f,
        firstName: f.firstName.trim(),
        lastName: f.lastName.trim(),
        email: f.email.trim(),
        phone: f.phone || undefined,
        // Admin always sends the selected value (null = unassign); doctors send nothing.
        ...(isAdmin ? { doctorId: doctorId ? Number(doctorId) : null } : {}),
      } as PatientRequest);
    } catch (err) {
      if (err instanceof ApiError) {
        setErrors(err.fieldErrors);
        setServerError(err.message + (err.requestId ? ` (request ${err.requestId})` : ''));
      } else setServerError('Unexpected error');
      setSaving(false);
    }
  }

  const field = (k: keyof Fields, label: string, input: ReactNode) => (
    <label className="field">
      <span>{label}</span>
      {input}
      {errors[k] && <small className="err">{errors[k]}</small>}
    </label>
  );

  return (
    <form onSubmit={submit} noValidate>
      <h2>{patient ? 'Edit patient' : 'Add patient'}</h2>
      {serverError && <div className="banner error">{serverError}</div>}
      <div className="grid">
        {field('firstName', 'First name *', <input value={f.firstName} onChange={set('firstName')} maxLength={100} />)}
        {field('lastName', 'Last name *', <input value={f.lastName} onChange={set('lastName')} maxLength={100} />)}
        {field('email', 'Email *', <input type="email" value={f.email} onChange={set('email')} />)}
        {field('phone', 'Phone (10 digits)', <input inputMode="numeric" value={f.phone} onChange={set('phone')} />)}
        {field('dateOfBirth', 'Date of birth *', <input type="date" value={f.dateOfBirth} onChange={set('dateOfBirth')} />)}
        {field(
          'gender',
          'Gender *',
          <select value={f.gender} onChange={set('gender')}>
            <option value="">Select...</option>
            {GENDERS.map((g) => (
              <option key={g}>{g}</option>
            ))}
          </select>,
        )}
        {field(
          'bloodGroup',
          'Blood group *',
          <select value={f.bloodGroup} onChange={set('bloodGroup')}>
            <option value="">Select...</option>
            {BLOOD_GROUPS.map((g) => (
              <option key={g}>{g}</option>
            ))}
          </select>,
        )}
        {isAdmin && (
          <label className="field">
            <span>Doctor</span>
            <select value={doctorId} onChange={(ev) => setDoctorId(ev.target.value)}>
              <option value="">Unassigned</option>
              {/* Keep the current doctor selectable even if the list failed to load or they are disabled. */}
              {patient?.doctorId != null && !doctors.some((d) => d.id === patient.doctorId) && (
                <option value={patient.doctorId}>{patient.doctorName ?? `Doctor #${patient.doctorId}`}</option>
              )}
              {doctors
                .filter((d) => d.enabled || String(d.id) === doctorId)
                .map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.fullName}
                    {d.department ? ` - ${d.department}` : ''}
                  </option>
                ))}
            </select>
            {doctorsError && <small className="err">{doctorsError}</small>}
          </label>
        )}
      </div>
      <div className="actions">
        <button type="button" className="btn" onClick={onCancel} disabled={saving}>
          Cancel
        </button>
        <button type="submit" className="btn primary" disabled={saving}>
          {saving ? 'Saving...' : 'Save'}
        </button>
      </div>
    </form>
  );
}
