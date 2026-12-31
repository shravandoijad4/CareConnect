import { useEffect, useState } from 'react';
import PatientsPage from './pages/PatientsPage';
import AuditPage from './pages/AuditPage';
import DoctorsPage from './pages/DoctorsPage';
import AppointmentsPage from './pages/AppointmentsPage';
import LoginPage from './pages/LoginPage';
import RegisterClinicPage from './pages/RegisterClinicPage';
import { AuthProvider, useAuth } from './auth/AuthContext';
import { ToastProvider } from './components/Toast';

export type Theme = 'dark' | 'light';
type Page = 'patients' | 'doctors' | 'appointments' | 'audit';
type PreAuthScreen = 'login' | 'register';

const THEME_KEY = 'careconnect.theme';

function loadTheme(): Theme {
  try {
    const saved = localStorage.getItem(THEME_KEY);
    return saved === 'light' || saved === 'dark' ? saved : 'dark';
  } catch {
    return 'dark';
  }
}

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return '?';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

function ThemeToggle({ theme, onToggle }: { theme: Theme; onToggle: () => void }) {
  return (
    <button
      type="button"
      className="icon-btn"
      onClick={onToggle}
      title={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
      aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
    >
      {theme === 'dark' ? (
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <circle cx="12" cy="12" r="4" />
          <path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41" />
        </svg>
      ) : (
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z" />
        </svg>
      )}
    </button>
  );
}

function Shell({ theme, onToggleTheme }: { theme: Theme; onToggleTheme: () => void }) {
  const { session, isAdmin, logout } = useAuth();
  const [page, setPage] = useState<Page>('patients');
  const [preAuth, setPreAuth] = useState<PreAuthScreen>('login');

  if (!session) {
    return preAuth === 'register' ? (
      <RegisterClinicPage
        theme={theme}
        onToggleTheme={onToggleTheme}
        onBackToLogin={() => setPreAuth('login')}
      />
    ) : (
      <LoginPage theme={theme} onToggleTheme={onToggleTheme} onShowRegister={() => setPreAuth('register')} />
    );
  }

  const current: Page = page === 'audit' && !isAdmin ? 'patients' : page;

  return (
    <>
      <header className="topbar">
        <div className="topbar-inner">
          <div className="brand">
            <span className="brand-mark" aria-hidden="true">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor">
                <path d="M10 4h4v6h6v4h-6v6h-4v-6H4v-4h6V4z" />
              </svg>
            </span>
            <div>
              <span className="brand-title">CareConnect</span>
              <span className="brand-sub">Clinic Portal</span>
            </div>
          </div>

          <nav aria-label="Main navigation">
            <button
              type="button"
              className={`nav-btn ${current === 'patients' ? 'active' : ''}`}
              onClick={() => setPage('patients')}
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" />
                <circle cx="9" cy="7" r="4" />
                <path d="M22 21v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75" />
              </svg>
              Patients
            </button>

            <button
              type="button"
              className={`nav-btn ${current === 'doctors' ? 'active' : ''}`}
              onClick={() => setPage('doctors')}
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                <path d="M4.8 2.3A.3.3 0 1 0 5 2H4a2 2 0 0 0-2 2v5a6 6 0 0 0 6 6v0a6 6 0 0 0 6-6V4a2 2 0 0 0-2-2h-1a.2.2 0 1 0 .3.3" />
                <path d="M8 15v1a6 6 0 0 0 6 6v0a6 6 0 0 0 6-6v-4" />
                <circle cx="20" cy="10" r="2" />
              </svg>
              Doctors
            </button>

            <button
              type="button"
              className={`nav-btn ${current === 'appointments' ? 'active' : ''}`}
              onClick={() => setPage('appointments')}
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                <rect x="3" y="4" width="18" height="18" rx="2" />
                <path d="M16 2v4M8 2v4M3 10h18" />
              </svg>
              Appointments
            </button>

            {isAdmin && (
              <button
                type="button"
                className={`nav-btn ${current === 'audit' ? 'active' : ''}`}
                onClick={() => setPage('audit')}
              >
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                  <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
                </svg>
                Audit Log
              </button>
            )}
          </nav>

          <div className="topbar-right">
            <ThemeToggle theme={theme} onToggle={onToggleTheme} />
            <div className="user-chip">
              <span className="avatar">{initials(session.fullName)}</span>
              <span className="user-meta">
                <span>{session.fullName}</span>
                <span className={`role-pill ${isAdmin ? 'admin' : ''}`}>{session.role}</span>
              </span>
            </div>
            <button type="button" className="btn sm" onClick={logout}>
              Sign out
            </button>
          </div>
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
  const [theme, setTheme] = useState<Theme>(() => loadTheme());

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    try {
      localStorage.setItem(THEME_KEY, theme);
    } catch {
      /* storage blocked */
    }
  }, [theme]);

  const toggleTheme = () => setTheme((t) => (t === 'dark' ? 'light' : 'dark'));

  return (
    <ToastProvider>
      <AuthProvider>
        <Shell theme={theme} onToggleTheme={toggleTheme} />
      </AuthProvider>
    </ToastProvider>
  );
}
