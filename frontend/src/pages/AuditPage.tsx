import { useCallback, useEffect, useMemo, useState } from 'react';
import { listAuditLogs, type AuditLog } from '../api/audit';

const ACTION_LABELS: Record<string, { verb: string; cls: string }> = {
  CREATE: { verb: 'created', cls: 'create' },
  VIEW: { verb: 'viewed', cls: 'view' },
  UPDATE: { verb: 'updated', cls: 'update' },
  DELETE: { verb: 'deleted', cls: 'delete' },
};

const FIELD_LABELS: Record<string, string> = {
  firstName: 'First name',
  lastName: 'Last name',
  email: 'Email',
  phone: 'Phone',
  dateOfBirth: 'Date of birth',
  gender: 'Gender',
  bloodGroup: 'Blood group',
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
              <strong>{label(field)}:</strong> <span className="old">{show(ch.old)}</span> <span aria-hidden>→</span>{' '}
              <span className="new">{show(ch.new)}</span>
            </li>
          );
        })}
      </ul>
    );
  }

  if (isObject(d.deletedRecord)) {
    return (
      <div className="deleted-record">
        <span className="muted">Record before deletion:</span>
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
      <h2 className="page-title">Activity log</h2>
      <p className="muted">A record of everything done to patient data: who did it, when, and what changed.</p>

      <div className="chips">
        <button className={'chip' + (action === '' ? ' active' : '')} onClick={() => setAction('')}>
          All ({logs.length})
        </button>
        {Object.entries(ACTION_LABELS).map(([key, a]) => (
          <button
            key={key}
            className={`chip ${a.cls}` + (action === key ? ' active' : '')}
            onClick={() => setAction(action === key ? '' : key)}
          >
            {key[0] + key.slice(1).toLowerCase()} ({counts[key] ?? 0})
          </button>
        ))}
      </div>

      <div className="toolbar">
        <input
          placeholder="Filter by patient ID"
          inputMode="numeric"
          value={patientId}
          onChange={(e) => setPatientId(e.target.value.replace(/\D/g, ''))}
        />
        <button className="btn" onClick={() => void load()}>
          Refresh
        </button>
      </div>

      {loading && <p className="state">Loading...</p>}
      {error && <div className="banner error">{error}</div>}
      {!loading && !error && visible.length === 0 && <p className="state">No activity found.</p>}

      {!loading && !error && visible.length > 0 && (
        <ol className="timeline">
          {visible.map((l) => {
            const a = ACTION_LABELS[l.action] ?? { verb: l.action.toLowerCase(), cls: 'view' };
            const entity = l.entityType.charAt(0) + l.entityType.slice(1).toLowerCase();
            return (
              <li key={l.id} className={`event ${a.cls}`}>
                <div className="event-head">
                  <span className={`badge ${a.cls}`}>{l.action}</span>
                  <span className="event-title">
                    {entity}
                    {l.entityId != null ? ` #${l.entityId}` : ''} was {a.verb}
                  </span>
                  <time className="muted" title={new Date(l.createdAt).toLocaleString()}>
                    {timeAgo(l.createdAt)} · {new Date(l.createdAt).toLocaleString()}
                  </time>
                </div>
                <Details log={l} />
                <details className="tech">
                  <summary>Technical info</summary>
                  <div>
                    By: {l.performedBy ?? 'unknown'} · IP: {l.ipAddress ?? '-'} · Request:{' '}
                    <span className="mono">{l.requestId ?? '-'}</span>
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
