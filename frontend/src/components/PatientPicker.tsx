import { useEffect, useRef, useState } from 'react';
import { listPatients, type Patient } from '../api/patients';

const SEARCH_DEBOUNCE_MS = 300;
const MAX_RESULTS = 10;

export default function PatientPicker({
  selectedId,
  selectedName,
  onSelect,
  onClear,
  disabled,
}: {
  selectedId: number;
  selectedName: string;
  onSelect: (id: number, name: string) => void;
  onClear: () => void;
  disabled?: boolean;
}) {
  const [term, setTerm] = useState('');
  const [results, setResults] = useState<Patient[]>([]);
  const [searching, setSearching] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [searchedTerm, setSearchedTerm] = useState('');

  const latestRequest = useRef(0);

  useEffect(() => {
    if (selectedId) {
      latestRequest.current++;
      return;
    }
    const query = term.trim();
    if (!query) {
      latestRequest.current++;
      setResults([]);
      setSearching(false);
      setError(null);
      setSearchedTerm('');
      return;
    }
    setSearching(true);
    const timer = setTimeout(() => {
      const requestId = ++latestRequest.current;
      listPatients({ search: query, size: MAX_RESULTS })
        .then((page) => {
          if (requestId !== latestRequest.current) return;
          setResults(page.content);
          setSearchedTerm(query);
          setError(null);
          setSearching(false);
        })
        .catch((e: unknown) => {
          if (requestId !== latestRequest.current) return;
          setResults([]);
          setSearchedTerm(query);
          setError(e instanceof Error ? e.message : 'Could not search patients');
          setSearching(false);
        });
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [term, selectedId]);

  if (selectedId) {
    return (
      <div className="picker-selected">
        <div>
          <div className="cell-primary">{selectedName || `Patient #${selectedId}`}</div>
          <div className="cell-sub mono">Patient #{selectedId}</div>
        </div>
        <button
          type="button"
          className="btn sm"
          disabled={disabled}
          onClick={() => {
            setTerm('');
            setResults([]);
            setSearchedTerm('');
            onClear();
          }}
        >
          Change
        </button>
      </div>
    );
  }

  return (
    <div className="picker">
      <input
        type="search"
        autoComplete="off"
        placeholder="Search patient by name, email or phone…"
        value={term}
        disabled={disabled}
        onChange={(e) => setTerm(e.target.value)}
      />
      {error && <small className="err">{error}</small>}
      {!error && searching && <span className="field-hint">Searching…</span>}
      {!error && !searching && !term.trim() && (
        <span className="field-hint">Start typing to find a patient — the whole directory is searched.</span>
      )}
      {!error && !searching && term.trim() !== '' && searchedTerm === term.trim() && results.length === 0 && (
        <span className="field-hint">No patient matches “{searchedTerm}”.</span>
      )}
      {!searching && results.length > 0 && (
        <ul className="picker-results">
          {results.map((p) => (
            <li key={p.id}>
              <button type="button" className="picker-option" onClick={() => onSelect(p.id, `${p.firstName} ${p.lastName}`)}>
                <span className="cell-primary">
                  {p.firstName} {p.lastName}
                </span>
                <span className="cell-sub">
                  {p.email}
                  {p.phone ? ` · ${p.phone}` : ''}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {!searching && results.length === MAX_RESULTS && (
        <span className="field-hint">Showing the first {MAX_RESULTS} matches — refine the search to narrow it down.</span>
      )}
    </div>
  );
}
