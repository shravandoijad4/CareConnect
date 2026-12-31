import { useState, type FormEvent } from 'react';
import { ApiError, BASE_URL } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import type { Theme } from '../App';

interface LoginPageProps {
  theme: Theme;
  onToggleTheme: () => void;
  onShowRegister: () => void;
}

export default function LoginPage({ theme, onToggleTheme, onShowRegister }: LoginPageProps) {
  const { login } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await login(email.trim(), password);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        setError('Invalid email or password.');
      } else {
        setError(err instanceof Error ? err.message : 'Sign-in failed.');
      }
      setBusy(false);
    }
  }

  return (
    <div className="login-shell">
      <div className="login-topbar">
        <button
          type="button"
          className="btn sm"
          onClick={onToggleTheme}
          aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
        >
          {theme === 'dark' ? '☀ Light mode' : '☾ Dark mode'}
        </button>
      </div>

      <div className="login-grid">
        <aside className="login-aside">
          <div>
            <div className="brand">
              <span className="brand-mark" aria-hidden="true">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor">
                  <path d="M10 4h4v6h6v4h-6v6h-4v-6H4v-4h6V4z" />
                </svg>
              </span>
              <div>
                <span className="brand-title">CareConnect</span>
                <span className="brand-sub">Clinic Management Platform</span>
              </div>
            </div>

            <h2>Coordinated care for patients, doctors, and clinic operations.</h2>
            <p>One secure workspace connected through the CareConnect API Gateway.</p>

            <ul className="feature-list">
              <li>
                <span className="feature-dot">✓</span>
                <span>Patient records with instant doctor claiming and assignment</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>Clinic-wide appointment scheduling with role-enforced ownership</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>Doctor directory, specializations, and account controls</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>Complete audit trail for patient record compliance</span>
              </li>
            </ul>
          </div>

          <span className="muted mono">Gateway: {BASE_URL}</span>
        </aside>

        <form className="login-card" onSubmit={(e) => void onSubmit(e)}>
          <h1>Welcome back</h1>
          <p className="muted">Sign in with your staff credentials to continue.</p>

          {error && (
            <div className="banner error" role="alert">
              <span>{error}</span>
            </div>
          )}

          <label className="field">
            <span className="field-label">
              Email address<span className="req">*</span>
            </span>
            <input
              type="email"
              autoComplete="username"
              placeholder="name@careconnect.local"
              required
              autoFocus
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </label>

          <label className="field">
            <span className="field-label">
              Password<span className="req">*</span>
            </span>
            <div className="password-wrap">
              <input
                type={showPassword ? 'text' : 'password'}
                autoComplete="current-password"
                placeholder="Enter your password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
              <button
                type="button"
                className="password-toggle"
                onClick={() => setShowPassword((s) => !s)}
                aria-label={showPassword ? 'Hide password' : 'Show password'}
              >
                {showPassword ? 'Hide' : 'Show'}
              </button>
            </div>
          </label>

          <button className="btn primary" type="submit" disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in'}
          </button>

          <p className="auth-switch">
            New clinic?{' '}
            <button type="button" className="link-btn" onClick={onShowRegister}>
              Register your clinic
            </button>
          </p>
        </form>
      </div>
    </div>
  );
}
