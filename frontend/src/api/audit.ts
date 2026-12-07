import { request } from './client';

export interface AuditLog {
  id: number;
  action: string;
  entityType: string;
  entityId: number | null;
  performedBy: string | null;
  requestId: string | null;
  ipAddress: string | null;
  details: unknown;
  createdAt: string;
}

export function listAuditLogs(entityType?: string, entityId?: string): Promise<AuditLog[]> {
  const q = new URLSearchParams();
  if (entityType) q.set('entityType', entityType);
  if (entityId) q.set('entityId', entityId);
  const s = q.toString();
  return request<AuditLog[]>('/api/audit-logs' + (s ? `?${s}` : ''));
}
