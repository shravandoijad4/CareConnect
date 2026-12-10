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
  expiresAt: number; // epoch ms
}

const KEY = 'careconnect.session';

export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return null;
    const s = JSON.parse(raw) as Session;
    if (!s.token || Date.now() >= s.expiresAt) {
      localStorage.removeItem(KEY);
      return null;
    }
    return s;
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
    expiresAt: Date.now() + r.expiresInSeconds * 1000,
  };
  saveSession(session);
  return session;
}
