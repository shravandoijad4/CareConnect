import { useState } from 'react';
import PatientsPage from './pages/PatientsPage';
import AuditPage from './pages/AuditPage';

export default function App() {
  const [page, setPage] = useState<'patients' | 'audit'>('patients');
  return (
    <>
      <header className="topbar">
        <h1>CareConnect</h1>
        <nav>
          <button className={page === 'patients' ? 'active' : ''} onClick={() => setPage('patients')}>
            Patients
          </button>
          <button className={page === 'audit' ? 'active' : ''} onClick={() => setPage('audit')}>
            Audit log
          </button>
        </nav>
      </header>
      <main>{page === 'patients' ? <PatientsPage /> : <AuditPage />}</main>
    </>
  );
}
