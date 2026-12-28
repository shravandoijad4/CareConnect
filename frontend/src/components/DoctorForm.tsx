import { useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '../api/client';
import type { CreateDoctorRequest, Doctor } from '../api/doctors';

type Fields = Record<keyof CreateDoctorRequest, string>;

function validate(f: Fields, adding: boolean): Record<string, string> {
  const e: Record<string, string> = {};
  if (!f.fullName.trim()) e.fullName = 'Full name is required';
  else if (f.fullName.length > 100) e.fullName = 'Must be at most 100 characters';
  if (!f.specialization.trim()) e.specialization = 'Specialization is required';
  if (!f.licenseNumber.trim()) e.licenseNumber = 'License number is required';
  if (adding) {
    if (!f.email.trim()) e.email = 'Email is required';
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(f.email.trim())) e.email = 'Email format is invalid';
    if (f.password.length < 8) e.password = 'Password must be at least 8 characters';
  }
  if (f.yearsExperience && !/^\d+$/.test(f.yearsExperience)) e.yearsExperience = 'Enter a whole number';
  else if (Number(f.yearsExperience) > 80) e.yearsExperience = 'Must be at most 80';
  return e;
}

interface Props {
  doctor: Doctor | null;
  onSubmit: (d: CreateDoctorRequest) => Promise<void>;
  onCancel: () => void;
}

export default function DoctorForm({ doctor, onSubmit, onCancel }: Props) {
  const adding = doctor === null;

  const [f, setF] = useState<Fields>({
    fullName: doctor?.fullName ?? '',
    email: doctor?.email ?? '',
    password: '',
    specialization: doctor?.specialization ?? '',
    licenseNumber: doctor?.licenseNumber ?? '',
    phone: doctor?.phone ?? '',
    department: doctor?.department ?? '',
    yearsExperience: doctor?.yearsExperience != null ? String(doctor.yearsExperience) : '',
    bio: doctor?.bio ?? '',
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const set = (k: keyof Fields) => (ev: { target: { value: string } }) => setF({ ...f, [k]: ev.target.value });

  async function submit(ev: FormEvent) {
    ev.preventDefault();
    setServerError(null);
    const v = validate(f, adding);
    setErrors(v);
    if (Object.keys(v).length) return;
    setSaving(true);
    try {
      await onSubmit({
        fullName: f.fullName.trim(),
        email: f.email.trim(),
        password: f.password,
        specialization: f.specialization.trim(),
        licenseNumber: f.licenseNumber.trim(),
        phone: f.phone.trim() || undefined,
        department: f.department.trim() || undefined,
        yearsExperience: f.yearsExperience ? Number(f.yearsExperience) : undefined,
        bio: f.bio.trim() || undefined,
      });
    } catch (err) {
      if (err instanceof ApiError) {
        setErrors(err.fieldErrors);
        setServerError(err.message + (err.requestId ? ` (request ${err.requestId})` : ''));
      } else {
        setServerError('Unexpected error while saving doctor');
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
          'fullName',
          'Full name',
          true,
          <input placeholder="Dr. Rohan Rao" value={f.fullName} onChange={set('fullName')} maxLength={100} />,
        )}
        {field(
          'email',
          'Login email',
          true,
          <input
            type="email"
            placeholder="dr.rao@careconnect.local"
            value={f.email}
            onChange={set('email')}
            disabled={!adding}
          />,
        )}
        {adding &&
          field(
            'password',
            'Temporary password (min 8 chars)',
            true,
            <input
              type="password"
              placeholder="At least 8 characters"
              value={f.password}
              onChange={set('password')}
              maxLength={72}
            />,
            true,
          )}
        {field(
          'specialization',
          'Specialization',
          true,
          <input
            placeholder="Cardiology"
            value={f.specialization}
            onChange={set('specialization')}
            maxLength={100}
          />,
        )}
        {field(
          'licenseNumber',
          'Medical license number',
          true,
          <input placeholder="MCI-20491" value={f.licenseNumber} onChange={set('licenseNumber')} maxLength={50} />,
        )}
        {field(
          'department',
          'Department',
          false,
          <input placeholder="Outpatient Cardiology" value={f.department} onChange={set('department')} maxLength={100} />,
        )}
        {field(
          'yearsExperience',
          'Years of experience',
          false,
          <input
            inputMode="numeric"
            placeholder="12"
            value={f.yearsExperience}
            onChange={set('yearsExperience')}
          />,
        )}
        {field(
          'phone',
          'Contact phone',
          false,
          <input placeholder="+91 98765 43210" value={f.phone} onChange={set('phone')} maxLength={30} />,
          true,
        )}
        {field(
          'bio',
          'Clinical bio & notes',
          false,
          <textarea
            placeholder="Areas of focus, clinic hours, or credentials…"
            value={f.bio}
            onChange={set('bio')}
            maxLength={1000}
            rows={3}
          />,
          true,
        )}
      </div>
      <div className="actions">
        <button type="button" className="btn" onClick={onCancel} disabled={saving}>
          Cancel
        </button>
        <button type="submit" className="btn primary" disabled={saving}>
          {saving ? 'Saving…' : adding ? 'Create doctor account' : 'Save changes'}
        </button>
      </div>
    </form>
  );
}
