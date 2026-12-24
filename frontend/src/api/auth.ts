import { request } from './client';

export type Role = 'ADMIN' | 'DOCTOR';

export interface LoginResponse {
  token: string;
  tokenType: string;
  expiresInSeconds: number;
  email: string;
  fullName: string;
  role: Role;
}

export interface Session {
  token: string;
  email: string;
  fullName: string;
  role: Role;
  doctorId: number | null;
  expiresAt: number; // epoch ms
}

const KEY = 'careconnect.session';

export function doctorIdFromToken(token: string): number | null {
  try {
    const payload = token.split('.')[1];
    if (!payload) return null;
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
    const claims = JSON.parse(atob(padded)) as { doctorId?: unknown };
    const id = Number(claims.doctorId);
    return Number.isFinite(id) ? id : null;
  } catch {
    return null;
  }
}

export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return null;
    const s = JSON.parse(raw) as Session;
    if (!s.token || Date.now() >= s.expiresAt) {
      localStorage.removeItem(KEY);
      return null;
    }
    return { ...s, doctorId: doctorIdFromToken(s.token) };
  } catch {
    return null;
  }
}

export function saveSession(s: Session) {
  localStorage.setItem(KEY, JSON.stringify(s));
}

export function clearSession() {
  localStorage.removeItem(KEY);
}

export function getToken(): string | null {
  return loadSession()?.token ?? null;
}

export async function login(email: string, password: string): Promise<Session> {
  const r = await request<LoginResponse>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password }),
  });
  const session: Session = {
    token: r.token,
    email: r.email,
    fullName: r.fullName,
    role: r.role,
    doctorId: doctorIdFromToken(r.token),
    expiresAt: Date.now() + r.expiresInSeconds * 1000,
  };
  saveSession(session);
  return session;
}
