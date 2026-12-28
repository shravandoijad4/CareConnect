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
        ...(isAdmin ? { doctorId: doctorId ? Number(doctorId) : null } : {}),
      } as PatientRequest);
    } catch (err) {
      if (err instanceof ApiError) {
        setErrors(err.fieldErrors);
        setServerError(err.message + (err.requestId ? ` (request ${err.requestId})` : ''));
      } else {
        setServerError('Unexpected error while saving patient');
      }
      setSaving(false);
    }
  }

  const field = (k: keyof Fields, label: string, required: boolean, input: ReactNode, full = false) => (
    <label className={`field ${full ? 'full' : ''}`}>
      <span className="field-label">
        {label}
        {required && <span className="req">*</span>}
      </span>
      {input}
      {errors[k] && <small className="err">{errors[k]}</small>}
    </label>
  );

  return (
    <form onSubmit={(e) => void submit(e)} noValidate>
      {serverError && (
        <div className="banner error" role="alert">
          <span>{serverError}</span>
        </div>
      )}
      <div className="grid">
        {field(
          'firstName',
          'First name',
          true,
          <input placeholder="Asha" value={f.firstName} onChange={set('firstName')} maxLength={100} />,
        )}
        {field(
          'lastName',
          'Last name',
          true,
          <input placeholder="Mehta" value={f.lastName} onChange={set('lastName')} maxLength={100} />,
        )}
        {field(
          'email',
          'Email address',
          true,
          <input type="email" placeholder="asha.mehta@example.com" value={f.email} onChange={set('email')} />,
        )}
        {field(
          'phone',
          'Phone (10 digits)',
          false,
          <input inputMode="numeric" placeholder="9876543210" maxLength={10} value={f.phone} onChange={set('phone')} />,
        )}
        {field(
          'dateOfBirth',
          'Date of birth',
          true,
          <input
            type="date"
            max={new Date().toISOString().slice(0, 10)}
            value={f.dateOfBirth}
            onChange={set('dateOfBirth')}
          />,
        )}
        {field(
          'gender',
          'Gender',
          true,
          <select value={f.gender} onChange={set('gender')}>
            <option value="">Select gender…</option>
            {GENDERS.map((g) => (
              <option key={g} value={g}>
                {g[0] + g.slice(1).toLowerCase()}
              </option>
            ))}
          </select>,
        )}
        {field(
          'bloodGroup',
          'Blood group',
          true,
          <select value={f.bloodGroup} onChange={set('bloodGroup')}>
            <option value="">Select blood group…</option>
            {BLOOD_GROUPS.map((g) => (
              <option key={g} value={g}>
                {g}
              </option>
            ))}
          </select>,
        )}
        {isAdmin && (
          <label className="field">
            <span className="field-label">Assigned doctor</span>
            <select value={doctorId} onChange={(ev) => setDoctorId(ev.target.value)}>
              <option value="">Unassigned</option>
              {patient?.doctorId != null && !doctors.some((d) => d.id === patient.doctorId) && (
                <option value={patient.doctorId}>{patient.doctorName ?? `Doctor #${patient.doctorId}`}</option>
              )}
              {doctors
                .filter((d) => d.enabled || String(d.id) === doctorId)
                .map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.fullName}
                    {d.department ? ` — ${d.department}` : ''}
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
          {saving ? 'Saving…' : patient ? 'Save changes' : 'Create patient'}
        </button>
      </div>
    </form>
  );
}
