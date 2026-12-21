export const BASE_URL: string =
  (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? 'http://localhost:8081';

export const APPOINTMENTS_BASE_URL: string =
  (import.meta.env.VITE_APPOINTMENTS_API_BASE_URL as string | undefined) ?? 'http://localhost:8082';

export interface ApiErrorBody {
  status: number;
  error: string;
  message: string;
  fieldErrors?: Record<string, string> | null;
  requestId?: string;
  timestamp?: string;
}

export class ApiError extends Error {
  status: number;
  fieldErrors: Record<string, string>;
  requestId?: string;
  constructor(status: number, message: string, fieldErrors?: Record<string, string> | null, requestId?: string) {
    super(message);
    this.status = status;
    this.fieldErrors = fieldErrors ?? {};
    this.requestId = requestId;
  }
}

/** Fired when the server rejects our token, so the app can drop the session and show the login page. */
export const UNAUTHORIZED_EVENT = 'careconnect:unauthorized';

function storedToken(): string | null {
  try {
    const raw = localStorage.getItem('careconnect.session');
    return raw ? ((JSON.parse(raw) as { token?: string }).token ?? null) : null;
  } catch {
    return null;
  }
}

export async function request<T>(path: string, init?: RequestInit, baseUrl: string = BASE_URL): Promise<T> {
  let res: Response;
  const token = storedToken();
  try {
    res = await fetch(baseUrl + path, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...init?.headers,
      },
    });
  } catch {
    throw new ApiError(0, `Cannot reach the server at ${baseUrl}. Is it running?`);
  }
  // A 401 on a call that carried a token means it expired or was revoked. (A failed login sends no token.)
  if (res.status === 401 && token) window.dispatchEvent(new Event(UNAUTHORIZED_EVENT));
  if (!res.ok) {
    let body: Partial<ApiErrorBody> = {};
    try {
      body = await res.json();
    } catch {
      /* non-JSON error */
    }
    throw new ApiError(res.status, body.message ?? `Request failed (${res.status})`, body.fieldErrors, body.requestId);
  }
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}
