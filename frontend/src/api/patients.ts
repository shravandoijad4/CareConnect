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
}

export interface Patient extends PatientRequest {
  id: number;
  createdAt: string;
  updatedAt: string;
}

export const listPatients = () => request<Patient[]>('/api/patients');
export const createPatient = (p: PatientRequest) =>
  request<Patient>('/api/patients', { method: 'POST', body: JSON.stringify(p) });
export const updatePatient = (id: number, p: PatientRequest) =>
  request<Patient>(`/api/patients/${id}`, { method: 'PUT', body: JSON.stringify(p) });
export const deletePatient = (id: number) => request<void>(`/api/patients/${id}`, { method: 'DELETE' });
