import { useCallback, useEffect, useState } from 'react';
import { listAuditLogs, type AuditLog } from '../api/audit';

export default function AuditPage() {
  const [logs, setLogs] = useState<AuditLog[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [entityType, setEntityType] = useState('');
  const [entityId, setEntityId] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setLogs(await listAuditLogs(entityType.trim().toUpperCase() || undefined, entityId.trim() || undefined));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load audit log');
    } finally {
      setLoading(false);
    }
  }, [entityType, entityId]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <section>
      <div className="toolbar">
        <input placeholder="Entity type (e.g. PATIENT)" value={entityType} onChange={(e) => setEntityType(e.target.value)} />
        <input
          placeholder="Entity id"
          inputMode="numeric"
          value={entityId}
          onChange={(e) => setEntityId(e.target.value.replace(/\D/g, ''))}
        />
        <button className="btn" onClick={() => void load()}>
          Refresh
        </button>
      </div>
      {loading && <p className="state">Loading...</p>}
      {error && <div className="banner error">{error}</div>}
      {!loading && !error && logs.length === 0 && <p className="state">No audit entries.</p>}
      {!loading && !error && logs.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Time</th>
                <th>Action</th>
                <th>Entity</th>
                <th>By</th>
                <th>IP</th>
                <th>Request</th>
                <th>Details</th>
              </tr>
            </thead>
            <tbody>
              {logs.map((l) => (
                <tr key={l.id}>
                  <td>{new Date(l.createdAt).toLocaleString()}</td>
                  <td>
                    <span className="tag">{l.action}</span>
                  </td>
                  <td>
                    {l.entityType}
                    {l.entityId != null ? ` #${l.entityId}` : ''}
                  </td>
                  <td>{l.performedBy ?? '-'}</td>
                  <td>{l.ipAddress ?? '-'}</td>
                  <td className="mono">{l.requestId ?? '-'}</td>
                  <td>{l.details ? <pre>{JSON.stringify(l.details, null, 1)}</pre> : '-'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
