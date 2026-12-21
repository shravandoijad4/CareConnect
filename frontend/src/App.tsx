import { useState } from 'react';
import PatientsPage from './pages/PatientsPage';
import AuditPage from './pages/AuditPage';
import DoctorsPage from './pages/DoctorsPage';
import AppointmentsPage from './pages/AppointmentsPage';
import LoginPage from './pages/LoginPage';
import { AuthProvider, useAuth } from './auth/AuthContext';

function Shell() {
  const { session, isAdmin, logout } = useAuth();
  const [page, setPage] = useState<'patients' | 'doctors' | 'appointments' | 'audit'>('patients');

  if (!session) return <LoginPage />;

  // Audit logs are ADMIN-only on the server; hide the tab for everyone else.
  const current = page === 'audit' && !isAdmin ? 'patients' : page;
  return (
    <>
      <header className="topbar">
        <h1>CareConnect</h1>
        <nav>
          <button className={current === 'patients' ? 'active' : ''} onClick={() => setPage('patients')}>
            Patients
          </button>
          <button className={current === 'doctors' ? 'active' : ''} onClick={() => setPage('doctors')}>
            Doctors
          </button>
          <button className={current === 'appointments' ? 'active' : ''} onClick={() => setPage('appointments')}>
            Appointments
          </button>
          {isAdmin && (
            <button className={current === 'audit' ? 'active' : ''} onClick={() => setPage('audit')}>
              Audit log
            </button>
          )}
        </nav>
        <div className="userbox">
          <span>
            {session.fullName} <small>({session.role})</small>
          </span>
          <button className="btn" onClick={logout}>
            Log out
          </button>
        </div>
      </header>
      <main>
        {current === 'patients' && <PatientsPage />}
        {current === 'doctors' && <DoctorsPage />}
        {current === 'appointments' && <AppointmentsPage />}
        {current === 'audit' && <AuditPage />}
      </main>
    </>
  );
}

export default function App() {
  return (
    <AuthProvider>
      <Shell />
    </AuthProvider>
  );
}
