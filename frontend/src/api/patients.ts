import { request } from './client';

export const GENDERS = ['MALE', 'FEMALE', 'OTHER'] as const;
export const BLOOD_GROUPS = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'] as const;
export type Gender = (typeof GENDERS)[number];
export type BloodGroup = (typeof BLOOD_GROUPS)[number];

export interface PatientRequest {
  firstName: string;
  lastName: string;
  email: string;
  phone?: string;
  dateOfBirth: string;
  gender: Gender;
  bloodGroup: BloodGroup;
  /** Honoured by the server only for ADMIN. For ADMIN, null/omitted UNASSIGNS the patient. */
  doctorId?: number | null;
}

/** What the backend returns. Doctor fields are null for unassigned patients. */
export interface Patient extends Omit<PatientRequest, 'doctorId'> {
  id: number;
  doctorId: number | null;
  doctorName: string | null;
  department: string | null;
  createdAt: string;
  updatedAt: string;
}

export const listPatients = () => request<Patient[]>('/api/patients');
export const createPatient = (p: PatientRequest) =>
  request<Patient>('/api/patients', { method: 'POST', body: JSON.stringify(p) });
export const updatePatient = (id: number, p: PatientRequest) =>
  request<Patient>(`/api/patients/${id}`, { method: 'PUT', body: JSON.stringify(p) });
export const deletePatient = (id: number) => request<void>(`/api/patients/${id}`, { method: 'DELETE' });
/** DOCTOR only: assign an unassigned patient to the logged-in doctor. 409 = someone else got there first. */
export const claimPatient = (id: number) => request<Patient>(`/api/patients/${id}/claim`, { method: 'POST' });
