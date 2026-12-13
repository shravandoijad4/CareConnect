import { request } from './client';

/** Fields an admin can edit on an existing doctor. Mirrors the backend UpdateDoctorRequest. */
export interface DoctorRequest {
  fullName: string;
  specialization: string;
  licenseNumber: string; // string, not number: licenses can contain letters
  phone?: string;        // string: keeps "+" and leading zeros
  department?: string;
  yearsExperience?: number;
  bio?: string;
}

/** Creating a doctor also creates their login, so it needs email and password. */
export interface CreateDoctorRequest extends DoctorRequest {
  email: string;
  password: string;
}

/** What the backend returns. Empty optional fields come back as null. */
export interface Doctor {
  id: number;
  userId: number;
  email: string;
  fullName: string;
  enabled: boolean;
  specialization: string;
  licenseNumber: string;
  phone: string | null;
  department: string | null;
  yearsExperience: number | null;
  bio: string | null;
  createdAt: string;
  updatedAt: string;
}

export const listDoctors = () => request<Doctor[]>('/api/doctors');

export const createDoctor = (d: CreateDoctorRequest) =>
  request<Doctor>('/api/doctors', { method: 'POST', body: JSON.stringify(d) });

export const updateDoctor = (id: number, d: DoctorRequest) =>
  request<Doctor>(`/api/doctors/${id}`, { method: 'PUT', body: JSON.stringify(d) });

// The backend reads "value" from the query string (@RequestParam), so there is no body.
export const setDoctorEnabled = (id: number, value: boolean) =>
  request<Doctor>(`/api/doctors/${id}/enabled?value=${value}`, { method: 'PATCH' });

export const myDoctorProfile = () => request<Doctor>('/api/doctors/me');
