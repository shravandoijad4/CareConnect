import { useCallback, useEffect, useState } from 'react';
import {
  createDoctor,
  listDoctors,
  setDoctorEnabled,
  updateDoctor,
  type CreateDoctorRequest,
  type Doctor,
} from '../api/doctors';
import { useAuth } from '../auth/AuthContext';
import DoctorForm from '../components/DoctorForm';
import Modal from '../components/Modal';

export default function DoctorsPage() {
  const { isAdmin } = useAuth();

  // State: data the page remembers. Changing it redraws the page.
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [adding, setAdding] = useState(false); // is the "Add" form open?
  const [editing, setEditing] = useState<Doctor | null>(null); // which doctor is being edited, if any
  const [actionError, setActionError] = useState<string | null>(null);

  // Fetch doctors from the backend and store them in state.
  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setDoctors(await listDoctors());
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load doctors');
    } finally {
      setLoading(false); // runs on success and on failure
    }
  }, []);

  // Run once when the page opens.
  useEffect(() => {
    void load();
  }, [load]);

  // Called by the form. If it throws, the form shows the error and stays open.
  async function save(req: CreateDoctorRequest) {
    if (editing) {
      // Editing: send only the profile fields. Email and password are not changeable here.
      const { email: _email, password: _password, ...profile } = req;
      await updateDoctor(editing.id, profile);
    } else {
      await createDoctor(req);
    }
    closeForm();
    await load(); // refresh the table
  }

  async function toggleEnabled(d: Doctor) {
    setActionError(null);
    try {
      await setDoctorEnabled(d.id, !d.enabled);
      await load();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Action failed');
    }
  }

  const closeForm = () => {
    setAdding(false);
    setEditing(null);
  };

  return (
    <section>
      {isAdmin && (
        <div className="toolbar">
          <button className="btn primary" onClick={() => setAdding(true)}>
            + Add doctor
          </button>
        </div>
      )}

      {actionError && <div className="banner error">{actionError}</div>}
      {loading && <p className="state">Loading...</p>}
      {error && (
        <div className="banner error">
          {error}{' '}
          <button className="btn" onClick={() => void load()}>
            Retry
          </button>
        </div>
      )}
      {!loading && !error && doctors.length === 0 && <p className="state">No doctors yet.</p>}
      {!loading && !error && doctors.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Specialization</th>
                <th>Department</th>
                <th>Phone</th>
                <th>Email</th>
                <th>Status</th>
                {isAdmin && <th></th>}
              </tr>
            </thead>
            <tbody>
              {doctors.map((d) => (
                <tr key={d.id}>
                  <td>{d.fullName}</td>
                  <td>{d.specialization}</td>
                  <td>{d.department ?? '-'}</td>
                  <td>{d.phone ?? '-'}</td>
                  <td>{d.email}</td>
                  <td>{d.enabled ? 'Active' : 'Disabled'}</td>
                  {isAdmin && (
                    <td className="row-actions">
                      <button className="btn" onClick={() => setEditing(d)}>
                        Edit
                      </button>
                      <button className={d.enabled ? 'btn danger' : 'btn'} onClick={() => void toggleEnabled(d)}>
                        {d.enabled ? 'Disable' : 'Enable'}
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {(adding || editing) && (
        <Modal onClose={closeForm}>
          <DoctorForm doctor={editing} onSubmit={save} onCancel={closeForm} />
        </Modal>
      )}
    </section>
  );
}
