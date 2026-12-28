import { request } from './client';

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

export const listAppointments = (filter?: { patientId?: number; doctorId?: number }) => {
  const params = new URLSearchParams();
  if (filter?.patientId != null) params.set('patientId', String(filter.patientId));
  if (filter?.doctorId != null) params.set('doctorId', String(filter.doctorId));
  const query = params.toString();
  return request<Appointment[]>(`/api/appointments${query ? `?${query}` : ''}`);
};

export const getAppointment = (id: number) => request<Appointment>(`/api/appointments/${id}`);

export const createAppointment = (a: CreateAppointmentRequest) =>
  request<Appointment>('/api/appointments', { method: 'POST', body: JSON.stringify(a) });

export const updateAppointment = (id: number, a: CreateAppointmentRequest) =>
  request<Appointment>(`/api/appointments/${id}`, { method: 'PUT', body: JSON.stringify(a) });

export const changeAppointmentStatus = (id: number, status: AppointmentStatus) =>
  request<Appointment>(`/api/appointments/${id}/status`, { method: 'PATCH', body: JSON.stringify({ status }) });

export const deleteAppointment = (id: number) =>
  request<void>(`/api/appointments/${id}`, { method: 'DELETE' });
