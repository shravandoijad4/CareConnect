import { useCallback, useEffect, useMemo, useState } from 'react';
import { listAuditLogs, type AuditLog } from '../api/audit';

const ACTION_LABELS: Record<string, { verb: string; cls: string; title: string }> = {
  CREATE: { verb: 'created', cls: 'create', title: 'Created' },
  UPDATE: { verb: 'updated', cls: 'update', title: 'Updated' },
  DELETE: { verb: 'deleted', cls: 'delete', title: 'Deleted' },
  VIEW: { verb: 'viewed', cls: 'view', title: 'Viewed' },
};

const FIELD_LABELS: Record<string, string> = {
  firstName: 'First name',
  lastName: 'Last name',
  email: 'Email',
  phone: 'Phone',
  dateOfBirth: 'Date of birth',
  gender: 'Gender',
  bloodGroup: 'Blood group',
  doctorId: 'Assigned doctor ID',
};

const label = (field: string) => FIELD_LABELS[field] ?? field;
const show = (v: unknown) => (v === null || v === undefined || v === '' ? 'empty' : String(v));
const isObject = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null;

function timeAgo(iso: string): string {
  const secs = Math.round((Date.now() - new Date(iso).getTime()) / 1000);
  if (secs < 60) return 'just now';
  const mins = Math.floor(secs / 60);
  if (mins < 60) return `${mins} min ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs} hr ago`;
  const days = Math.floor(hrs / 24);
  return `${days} day${days > 1 ? 's' : ''} ago`;
}

function Details({ log }: { log: AuditLog }) {
  const d = log.details;
  if (!isObject(d)) return null;

  if (isObject(d.changes)) {
    return (
      <ul className="changes">
        {Object.entries(d.changes).map(([field, c]) => {
          const ch = isObject(c) ? c : {};
          return (
            <li key={field}>
              <strong>{label(field)}:</strong> <span className="old">{show(ch.old)}</span>{' '}
              <span aria-hidden="true">→</span> <span className="new">{show(ch.new)}</span>
            </li>
          );
        })}
      </ul>
    );
  }

  if (isObject(d.deletedRecord)) {
    return (
      <div className="deleted-record">
        <span className="muted">Snapshot before deletion:</span>
        <dl>
          {Object.entries(d.deletedRecord).map(([field, v]) => (
            <div key={field}>
              <dt>{label(field)}</dt>
              <dd>{show(v)}</dd>
            </div>
          ))}
        </dl>
      </div>
    );
  }

  return <pre className="raw">{JSON.stringify(d, null, 2)}</pre>;
}

export default function AuditPage() {
  const [logs, setLogs] = useState<AuditLog[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [patientId, setPatientId] = useState('');
  const [action, setAction] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setLogs(await listAuditLogs(undefined, patientId.trim() || undefined));
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load audit log');
    } finally {
      setLoading(false);
    }
  }, [patientId]);

  useEffect(() => {
    void load();
  }, [load]);

  const visible = useMemo(() => (action ? logs.filter((l) => l.action === action) : logs), [logs, action]);
  const counts = useMemo(() => {
    const c: Record<string, number> = {};
    logs.forEach((l) => (c[l.action] = (c[l.action] ?? 0) + 1));
    return c;
  }, [logs]);

  return (
    <section>
      <div className="page-header">
        <div>
          <h2 className="page-title">Audit Log</h2>
          <p className="page-subtitle">
            Compliance trail of every create, view, update, and delete performed on patient records.
          </p>
        </div>
        <div className="header-actions">
          <button type="button" className="btn" onClick={() => void load()} disabled={loading}>
            ↻ Refresh
          </button>
        </div>
      </div>

      <div className="stats-grid">
        <button
          type="button"
          className={`stat-card ${action === '' ? 'active' : ''}`}
          onClick={() => setAction('')}
        >
          <span className="stat-label">All events</span>
          <span className="stat-value">{logs.length}</span>
          <span className="stat-meta">{patientId ? `Filtered to patient #${patientId}` : 'Recent audit history'}</span>
        </button>

        {Object.entries(ACTION_LABELS).map(([key, meta]) => (
          <button
            key={key}
            type="button"
            className={`stat-card ${action === key ? 'active' : ''}`}
            onClick={() => setAction(action === key ? '' : key)}
          >
            <span className="stat-label">{meta.title}</span>
            <span className="stat-value">{counts[key] ?? 0}</span>
            <span className="stat-meta">{key} actions</span>
          </button>
        ))}
      </div>

      <div className="toolbar">
        <div className="search-box">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
            <circle cx="11" cy="11" r="8" />
            <path d="m21 21-4.35-4.35" />
          </svg>
          <input
            type="search"
            placeholder="Filter by numeric patient ID (e.g. 12)…"
            inputMode="numeric"
            value={patientId}
            onChange={(e) => setPatientId(e.target.value.replace(/\D/g, ''))}
          />
          {patientId && (
            <button type="button" className="search-clear" aria-label="Clear patient ID" onClick={() => setPatientId('')}>
              ×
            </button>
          )}
        </div>

        <div className="filter-group">
          <button
            type="button"
            className={`pill-btn ${action === '' ? 'active' : ''}`}
            onClick={() => setAction('')}
          >
            All ({logs.length})
          </button>
          {Object.entries(ACTION_LABELS).map(([key, a]) => (
            <button
              key={key}
              type="button"
              className={`pill-btn ${action === key ? 'active' : ''}`}
              onClick={() => setAction(action === key ? '' : key)}
            >
              {a.title} ({counts[key] ?? 0})
            </button>
          ))}
        </div>
      </div>

      {error && (
        <div className="banner error" role="alert">
          <span>{error}</span>
          <button type="button" className="btn sm" onClick={() => void load()}>
            Retry
          </button>
        </div>
      )}

      {loading && (
        <div className="skeleton-card" aria-label="Loading audit log">
          <div className="skeleton-row" />
          <div className="skeleton-row" />
          <div className="skeleton-row" />
        </div>
      )}

      {!loading && !error && visible.length === 0 && (
        <div className="empty-state">
          <span className="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
            </svg>
          </span>
          <h3>No audit activity found</h3>
          <p>No recorded events match the selected action or patient ID filter.</p>
          {(action || patientId) && (
            <button
              type="button"
              className="btn"
              onClick={() => {
                setAction('');
                setPatientId('');
              }}
            >
              Reset filters
            </button>
          )}
        </div>
      )}

      {!loading && !error && visible.length > 0 && (
        <ol className="timeline">
          {visible.map((l) => {
            const a = ACTION_LABELS[l.action] ?? { verb: l.action.toLowerCase(), cls: 'view', title: l.action };
            const entity = l.entityType.charAt(0) + l.entityType.slice(1).toLowerCase();
            return (
              <li key={l.id} className={`event ${a.cls}`}>
                <div className="event-head">
                  <span className={`badge ${a.cls}`}>{l.action}</span>
                  <span className="event-title">
                    {entity}
                    {l.entityId != null ? ` #${l.entityId}` : ''} was {a.verb}
                  </span>
                  {l.performedBy && <span className="muted">by {l.performedBy}</span>}
                  <time className="muted" title={new Date(l.createdAt).toLocaleString()}>
                    {timeAgo(l.createdAt)} · {new Date(l.createdAt).toLocaleString()}
                  </time>
                </div>
                <Details log={l} />
                <details className="tech">
                  <summary>Technical metadata</summary>
                  <div className="tech-meta">
                    <span>Actor: {l.performedBy ?? 'unknown'}</span>
                    <span>IP: {l.ipAddress ?? '—'}</span>
                    <span>
                      Request ID: <span className="mono">{l.requestId ?? '—'}</span>
                    </span>
                  </div>
                </details>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}
