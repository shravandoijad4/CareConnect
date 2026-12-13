import { useState, type FormEvent, type ReactNode } from 'react';
import { ApiError } from '../api/client';
import type { CreateDoctorRequest, Doctor } from '../api/doctors';

// While typing, every input holds text, so the form keeps all values as strings.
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
  doctor: Doctor | null; // null = adding a new doctor, otherwise editing this one
  onSubmit: (d: CreateDoctorRequest) => Promise<void>;
  onCancel: () => void;
}

export default function DoctorForm({ doctor, onSubmit, onCancel }: Props) {
  const adding = doctor === null;

  // Start from the doctor's values when editing, or empty when adding. ?? turns null into ''.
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

  // Returns an onChange handler for one field: copy the old values, replace just that one.
  const set = (k: keyof Fields) => (ev: { target: { value: string } }) => setF({ ...f, [k]: ev.target.value });

  async function submit(ev: FormEvent) {
    ev.preventDefault(); // stop the browser's default page reload
    setServerError(null);
    const v = validate(f, adding);
    setErrors(v);
    if (Object.keys(v).length) return; // stop here if anything is invalid
    setSaving(true);
    try {
      await onSubmit({
        fullName: f.fullName.trim(),
        email: f.email.trim(),
        password: f.password,
        specialization: f.specialization.trim(),
        licenseNumber: f.licenseNumber.trim(),
        phone: f.phone.trim() || undefined, // empty text becomes "not sent"
        department: f.department.trim() || undefined,
        yearsExperience: f.yearsExperience ? Number(f.yearsExperience) : undefined,
        bio: f.bio.trim() || undefined,
      });
    } catch (err) {
      // Show the backend's own messages, e.g. 409 "license number already exists".
      if (err instanceof ApiError) {
        setErrors(err.fieldErrors);
        setServerError(err.message + (err.requestId ? ` (request ${err.requestId})` : ''));
      } else setServerError('Unexpected error');
      setSaving(false);
    }
  }

  // Small helper: label + input + error message under it.
  const field = (k: keyof Fields, label: string, input: ReactNode) => (
    <label className="field">
      <span>{label}</span>
      {input}
      {errors[k] && <small className="err">{errors[k]}</small>}
    </label>
  );

  return (
    <form onSubmit={submit} noValidate>
      <h2>{adding ? 'Add doctor' : 'Edit doctor'}</h2>
      {serverError && <div className="banner error">{serverError}</div>}
      <div className="grid">
        {field('fullName', 'Full name *', <input value={f.fullName} onChange={set('fullName')} maxLength={100} />)}
        {field('email', 'Email *', <input type="email" value={f.email} onChange={set('email')} disabled={!adding} />)}
        {adding &&
          field('password', 'Password * (min 8)', <input type="password" value={f.password} onChange={set('password')} maxLength={72} />)}
        {field('specialization', 'Specialization *', <input value={f.specialization} onChange={set('specialization')} maxLength={100} />)}
        {field('licenseNumber', 'License number *', <input value={f.licenseNumber} onChange={set('licenseNumber')} maxLength={50} />)}
        {field('phone', 'Phone', <input value={f.phone} onChange={set('phone')} maxLength={30} />)}
        {field('department', 'Department', <input value={f.department} onChange={set('department')} maxLength={100} />)}
        {field('yearsExperience', 'Years of experience', <input inputMode="numeric" value={f.yearsExperience} onChange={set('yearsExperience')} />)}
        {field('bio', 'Bio', <textarea value={f.bio} onChange={set('bio')} maxLength={1000} rows={3} />)}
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
