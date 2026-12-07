export const BASE_URL: string =
  (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? 'http://localhost:8081';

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

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await fetch(BASE_URL + path, {
      ...init,
      headers: { 'Content-Type': 'application/json', Accept: 'application/json', ...init?.headers },
    });
  } catch {
    throw new ApiError(0, `Cannot reach the server at ${BASE_URL}. Is it running?`);
  }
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
