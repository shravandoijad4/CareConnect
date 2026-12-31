import { request } from './client';

export interface ClinicRegistrationRequest {
  clinicName: string;
  slug: string;
  adminName: string;
  adminEmail: string;
  adminPassword: string;
}

export interface ClinicRegistrationResponse {
  status: string;
  message: string;
}

export const registerClinic = (r: ClinicRegistrationRequest) =>
  request<ClinicRegistrationResponse>('/api/clinics/register', {
    method: 'POST',
    body: JSON.stringify(r),
  });
