import { request } from './client';
import type { PageResponse } from './patients';

export type { PageResponse };

export const APPOINTMENT_STATUSES = ['SCHEDULED', 'COMPLETED', 'CANCELLED', 'RESCHEDULED'] as const;
export type AppointmentStatus = (typeof APPOINTMENT_STATUSES)[number];

export interface CreateAppointmentRequest {
  patientId: number;
  doctorId: number;
  appointmentDateTime: string;
}

export interface Appointment extends CreateAppointmentRequest {
  id: number;
  patientName: string;
  doctorName: string;
  status: AppointmentStatus;
}

/** Counts over every appointment, deliberately ignoring search, status and the date window. */
export interface AppointmentStats {
  total: number;
  scheduled: number;
  completed: number;
  rescheduled: number;
  cancelled: number;
}

export interface AppointmentQuery {
  page?: number;
  size?: number;
  /** Sending any sort turns OFF the server's upcoming-first window, so only send one deliberately. */
  sort?: string;
  search?: string;
  status?: AppointmentStatus;
  patientId?: number;
  doctorId?: number;
  /** ISO local date-time, inclusive. */
  from?: string;
  /** ISO local date-time, EXCLUSIVE. */
  to?: string;
}

export function listAppointments(query: AppointmentQuery = {}): Promise<PageResponse<Appointment>> {
  const params = new URLSearchParams();
  if (query.page !== undefined) params.set('page', String(query.page));
  if (query.size !== undefined) params.set('size', String(query.size));
  if (query.sort?.trim()) params.set('sort', query.sort.trim());
  if (query.search?.trim()) params.set('search', query.search.trim());
  if (query.status) params.set('status', query.status);
  if (query.patientId !== undefined) params.set('patientId', String(query.patientId));
  if (query.doctorId !== undefined) params.set('doctorId', String(query.doctorId));
  if (query.from?.trim()) params.set('from', query.from.trim());
  if (query.to?.trim()) params.set('to', query.to.trim());
  const qs = params.toString();
  return request<PageResponse<Appointment>>(`/api/appointments${qs ? `?${qs}` : ''}`);
}

export const appointmentStats = () => request<AppointmentStats>('/api/appointments/stats');

export const getAppointment = (id: number) => request<Appointment>(`/api/appointments/${id}`);

export const createAppointment = (a: CreateAppointmentRequest) =>
  request<Appointment>('/api/appointments', { method: 'POST', body: JSON.stringify(a) });

export const updateAppointment = (id: number, a: CreateAppointmentRequest) =>
  request<Appointment>(`/api/appointments/${id}`, { method: 'PUT', body: JSON.stringify(a) });

export const changeAppointmentStatus = (id: number, status: AppointmentStatus) =>
  request<Appointment>(`/api/appointments/${id}/status`, { method: 'PATCH', body: JSON.stringify({ status }) });

export const deleteAppointment = (id: number) =>
  request<void>(`/api/appointments/${id}`, { method: 'DELETE' });
