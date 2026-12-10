import { useCallback, useEffect, useMemo, useState } from 'react';
import { createPatient, deletePatient, listPatients, updatePatient, type Patient, type PatientRequest } from '../api/patients';
import { useAuth } from '../auth/AuthContext';
import Modal from '../components/Modal';
import PatientForm from '../components/PatientForm';

export default function PatientsPage() {
  const { isAdmin } = useAuth();
  const [patients, setPatients] = useState<Patient[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [editing, setEditing] = useState<Patient | null>(null);
  const [adding, setAdding] = useState(false);
  const [deleting, setDeleting] = useState<Patient | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setPatients(await listPatients());
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load patients');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return patients;
    return patients.filter((p) =>
      [p.firstName, p.lastName, p.email, p.phone ?? '', p.bloodGroup, p.gender].some((v) => v.toLowerCase().includes(q)),
    );
  }, [patients, search]);

  async function save(req: PatientRequest) {
    if (editing) await updatePatient(editing.id, req);
    else await createPatient(req);
    setEditing(null);
    setAdding(false);
    await load();
  }

  async function confirmDelete() {
    if (!deleting) return;
    try {
      await deletePatient(deleting.id);
      setDeleting(null);
      setDeleteError(null);
      await load();
    } catch (e) {
      setDeleteError(e instanceof Error ? e.message : 'Delete failed');
    }
  }

  const closeForm = () => {
    setAdding(false);
    setEditing(null);
  };

  return (
    <section>
      <div className="toolbar">
        <input type="search" placeholder="Search patients..." value={search} onChange={(e) => setSearch(e.target.value)} />
        <button className="btn primary" onClick={() => setAdding(true)}>
          + Add patient
        </button>
      </div>

      {loading && <p className="state">Loading...</p>}
      {error && (
        <div className="banner error">
          {error}{' '}
          <button className="btn" onClick={() => void load()}>
            Retry
          </button>
        </div>
      )}
      {!loading && !error && filtered.length === 0 && (
        <p className="state">{patients.length === 0 ? 'No patients yet. Add the first one.' : 'No patients match your search.'}</p>
      )}
      {!loading && !error && filtered.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Email</th>
                <th>Phone</th>
                <th>DOB</th>
                <th>Gender</th>
                <th>Blood</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((p) => (
                <tr key={p.id}>
                  <td>
                    {p.firstName} {p.lastName}
                  </td>
                  <td>{p.email}</td>
                  <td>{p.phone ?? '-'}</td>
                  <td>{p.dateOfBirth}</td>
                  <td>{p.gender}</td>
                  <td>{p.bloodGroup}</td>
                  <td className="row-actions">
                    <button className="btn" onClick={() => setEditing(p)}>
                      Edit
                    </button>
                    {isAdmin && (
                      <button
                        className="btn danger"
                        onClick={() => {
                          setDeleteError(null);
                          setDeleting(p);
                        }}
                      >
                        Delete
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {(adding || editing) && (
        <Modal onClose={closeForm}>
          <PatientForm patient={editing} onSubmit={save} onCancel={closeForm} />
        </Modal>
      )}
      {deleting && (
        <Modal onClose={() => setDeleting(null)}>
          <h2>Delete patient</h2>
          <p>
            Delete {deleting.firstName} {deleting.lastName}? This cannot be undone.
          </p>
          {deleteError && <div className="banner error">{deleteError}</div>}
          <div className="actions">
            <button className="btn" onClick={() => setDeleting(null)}>
              Cancel
            </button>
            <button className="btn danger" onClick={() => void confirmDelete()}>
              Delete
            </button>
          </div>
        </Modal>
      )}
    </section>
  );
}
