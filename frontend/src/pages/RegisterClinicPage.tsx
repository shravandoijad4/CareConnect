import { useState, type FormEvent } from 'react';
import { ApiError, BASE_URL } from '../api/client';
import { registerClinic } from '../api/clinics';
import type { Theme } from '../App';

interface RegisterClinicPageProps {
  theme: Theme;
  onToggleTheme: () => void;
  onBackToLogin: () => void;
}

const SLUG_PATTERN = /^[a-z0-9]+(-[a-z0-9]+)*$/;
const MIN_SLUG_LENGTH = 3;
const MAX_SLUG_LENGTH = 63;
const MIN_PASSWORD_LENGTH = 8;
const MAX_PASSWORD_LENGTH = 72;
const MAX_NAME_LENGTH = 200;
const MAX_EMAIL_LENGTH = 100;

const RESERVED_SLUGS = new Set([
  'www', 'api', 'admin', 'app', 'apps', 'default', 'mail', 'smtp', 'ftp', 'root',
  'support', 'help', 'status', 'static', 'assets', 'cdn', 'docs', 'blog', 'about',
  'test', 'dev', 'staging', 'prod', 'production', 'demo', 'login', 'logout', 'auth',
  'register', 'signup', 'gateway', 'eureka', 'swagger', 'actuator', 'health', 'metrics',
  'clinic', 'clinics', 'patient', 'patients', 'doctor', 'doctors', 'user', 'users',
  'appointment', 'appointments', 'billing', 'careconnect', 'localhost', 'null', 'undefined',
]);

type FieldErrors = Record<string, string>;

interface ClinicForm {
  clinicName: string;
  slug: string;
  adminName: string;
  adminEmail: string;
  adminPassword: string;
}

const EMPTY_FORM: ClinicForm = {
  clinicName: '',
  slug: '',
  adminName: '',
  adminEmail: '',
  adminPassword: '',
};

const KNOWN_FIELDS = new Set(Object.keys(EMPTY_FORM));

function suggestSlug(clinicName: string): string {
  return clinicName
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .slice(0, MAX_SLUG_LENGTH)
    .replace(/^-+|-+$/g, '');
}

function validate(form: ClinicForm): FieldErrors {
  const errors: FieldErrors = {};

  if (!form.clinicName.trim()) {
    errors.clinicName = 'Clinic name is required.';
  } else if (form.clinicName.trim().length > MAX_NAME_LENGTH) {
    errors.clinicName = `Clinic name must be at most ${MAX_NAME_LENGTH} characters.`;
  }

  const slug = form.slug.trim().toLowerCase();
  if (!slug) {
    errors.slug = 'Clinic address is required.';
  } else if (slug.length < MIN_SLUG_LENGTH || slug.length > MAX_SLUG_LENGTH) {
    errors.slug = `Clinic address must be ${MIN_SLUG_LENGTH} to ${MAX_SLUG_LENGTH} characters.`;
  } else if (!SLUG_PATTERN.test(slug)) {
    errors.slug = 'Use lowercase letters, digits and single inner hyphens only, for example sunrise-clinic.';
  } else if (RESERVED_SLUGS.has(slug)) {
    errors.slug = `The clinic address "${slug}" is reserved. Choose another.`;
  }

  if (!form.adminName.trim()) {
    errors.adminName = 'Administrator name is required.';
  } else if (form.adminName.trim().length > MAX_NAME_LENGTH) {
    errors.adminName = `Administrator name must be at most ${MAX_NAME_LENGTH} characters.`;
  }

  const email = form.adminEmail.trim();
  const at = email.indexOf('@');
  if (!email) {
    errors.adminEmail = 'Administrator email is required.';
  } else if (email.length > MAX_EMAIL_LENGTH) {
    errors.adminEmail = `Administrator email must be at most ${MAX_EMAIL_LENGTH} characters.`;
  } else if (at < 1 || at === email.length - 1) {
    errors.adminEmail = 'Enter a valid email address.';
  }

  if (!form.adminPassword) {
    errors.adminPassword = 'Administrator password is required.';
  } else if (
    form.adminPassword.length < MIN_PASSWORD_LENGTH ||
    form.adminPassword.length > MAX_PASSWORD_LENGTH
  ) {
    errors.adminPassword = `Password must be between ${MIN_PASSWORD_LENGTH} and ${MAX_PASSWORD_LENGTH} characters.`;
  }

  return errors;
}

export default function RegisterClinicPage({ theme, onToggleTheme, onBackToLogin }: RegisterClinicPageProps) {
  const [form, setForm] = useState<ClinicForm>(EMPTY_FORM);
  const [slugEdited, setSlugEdited] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [banner, setBanner] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [submitted, setSubmitted] = useState<string | null>(null);

  function set(key: keyof ClinicForm, value: string) {
    setForm((f) => ({ ...f, [key]: value }));
  }

  function onClinicNameChange(value: string) {
    setForm((f) => ({ ...f, clinicName: value, slug: slugEdited ? f.slug : suggestSlug(value) }));
  }

  function onSlugChange(value: string) {
    setSlugEdited(true);
    set('slug', value.toLowerCase());
  }

  function handleFailure(err: unknown) {
    if (!(err instanceof ApiError)) {
      setBanner(err instanceof Error ? err.message : 'Registration failed. Please try again.');
      return;
    }

    const message = err.message;
    const lower = message.toLowerCase();
    const needsFixing = 'Some details need fixing. See the fields below.';

    if (err.status === 400) {
      const fromServer: FieldErrors = {};
      for (const [field, text] of Object.entries(err.fieldErrors)) {
        if (KNOWN_FIELDS.has(field)) fromServer[field] = text;
      }
      if (Object.keys(fromServer).length > 0) {
        setErrors(fromServer);
        setBanner(needsFixing);
      } else if (lower.includes('clinic address')) {
        setErrors({ slug: message });
        setBanner(needsFixing);
      } else {
        setBanner(message);
      }
      return;
    }

    if (err.status === 409) {
      if (lower.includes('address') || lower.includes('slug')) {
        setErrors({ slug: 'That clinic address is already taken. Pick another one.' });
        setBanner('That clinic address is already taken.');
      } else if (lower.includes('email')) {
        setErrors({ adminEmail: 'An account already exists for this email address.' });
        setBanner('An account already exists for this email address.');
      } else {
        setBanner(message);
      }
      return;
    }

    if (err.status === 429) {
      setBanner('Too many registration attempts. Please try again later.');
      return;
    }

    setBanner(message);
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    if (busy) return;

    const found = validate(form);
    setErrors(found);
    if (Object.keys(found).length > 0) {
      setBanner('Some details need fixing. See the fields below.');
      return;
    }

    setBanner(null);
    setBusy(true);
    try {
      const response = await registerClinic({
        clinicName: form.clinicName.trim(),
        slug: form.slug.trim().toLowerCase(),
        adminName: form.adminName.trim(),
        adminEmail: form.adminEmail.trim(),
        adminPassword: form.adminPassword,
      });
      setSubmitted(response.message);
    } catch (err) {
      handleFailure(err);
    } finally {
      setBusy(false);
    }
  }

  const slugPreview = form.slug.trim().toLowerCase();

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

            <h2>Bring your clinic onto CareConnect.</h2>
            <p>Register once. Your clinic keeps its own patients, doctors, appointments and audit trail.</p>

            <ul className="feature-list">
              <li>
                <span className="feature-dot">✓</span>
                <span>Your records stay separated from every other clinic on the platform</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>The account you create here becomes your clinic&rsquo;s first administrator</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>That administrator then creates the doctor and staff logins</span>
              </li>
              <li>
                <span className="feature-dot">✓</span>
                <span>Every registration is reviewed before the clinic is switched on</span>
              </li>
            </ul>
          </div>

          <span className="muted mono">Gateway: {BASE_URL}</span>
        </aside>

        {submitted ? (
          <div className="login-card">
            <span className="pending-mark" aria-hidden="true">
              <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                <circle cx="12" cy="12" r="9" />
                <path d="M12 7v5l3 2" />
              </svg>
            </span>

            <h1>Registration received</h1>

            <div className="banner info" role="status">
              <span>{submitted}</span>
            </div>

            <p className="muted">
              Nothing is active yet. <strong>{form.clinicName.trim()}</strong> is waiting for a CareConnect
              operator to approve it.
            </p>
            <p className="muted">
              Signing in as <strong>{form.adminEmail.trim()}</strong> before then will be refused with
              &ldquo;Invalid email or password&rdquo;. That is the approval still pending, not a broken
              registration. Sign in once you are told the clinic has been approved.
            </p>

            <button className="btn primary" type="button" onClick={onBackToLogin}>
              Back to sign in
            </button>
          </div>
        ) : (
          <form className="login-card" onSubmit={(e) => void onSubmit(e)} noValidate>
            <h1>Register your clinic</h1>
            <p className="muted">Creates your clinic and its first administrator account.</p>

            {banner && (
              <div className="banner error" role="alert">
                <span>{banner}</span>
              </div>
            )}

            <label className="field">
              <span className="field-label">
                Clinic name<span className="req">*</span>
              </span>
              <input
                type="text"
                placeholder="Sunrise Clinic"
                maxLength={MAX_NAME_LENGTH}
                required
                autoFocus
                value={form.clinicName}
                onChange={(e) => onClinicNameChange(e.target.value)}
              />
              {errors.clinicName && <span className="err">{errors.clinicName}</span>}
            </label>

            <label className="field">
              <span className="field-label">
                Clinic address<span className="req">*</span>
              </span>
              <input
                type="text"
                placeholder="sunrise-clinic"
                maxLength={MAX_SLUG_LENGTH}
                required
                value={form.slug}
                onChange={(e) => onSlugChange(e.target.value)}
              />
              <span className="field-hint">
                Lowercase letters, digits, and single hyphens between them. {MIN_SLUG_LENGTH}&ndash;
                {MAX_SLUG_LENGTH} characters. Suggested from the clinic name until you edit it.
              </span>
              {slugPreview && (
                <span className="field-hint">
                  Your clinic is identified as <code className="mono">{slugPreview}</code>, and the name is
                  held for an address like <code className="mono">{slugPreview}.careconnect.app</code> later.
                  That address is not live yet.
                </span>
              )}
              {errors.slug && <span className="err">{errors.slug}</span>}
            </label>

            <label className="field">
              <span className="field-label">
                Administrator name<span className="req">*</span>
              </span>
              <input
                type="text"
                placeholder="Dr Asha Rao"
                maxLength={MAX_NAME_LENGTH}
                required
                value={form.adminName}
                onChange={(e) => set('adminName', e.target.value)}
              />
              {errors.adminName && <span className="err">{errors.adminName}</span>}
            </label>

            <label className="field">
              <span className="field-label">
                Administrator email<span className="req">*</span>
              </span>
              <input
                type="email"
                autoComplete="username"
                placeholder="admin@sunrise-clinic.test"
                maxLength={MAX_EMAIL_LENGTH}
                required
                value={form.adminEmail}
                onChange={(e) => set('adminEmail', e.target.value)}
              />
              {errors.adminEmail && <span className="err">{errors.adminEmail}</span>}
            </label>

            <label className="field">
              <span className="field-label">
                Administrator password<span className="req">*</span>
              </span>
              <div className="password-wrap">
                <input
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="new-password"
                  placeholder={`At least ${MIN_PASSWORD_LENGTH} characters`}
                  minLength={MIN_PASSWORD_LENGTH}
                  maxLength={MAX_PASSWORD_LENGTH}
                  required
                  value={form.adminPassword}
                  onChange={(e) => set('adminPassword', e.target.value)}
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
              <span className="field-hint">
                {MIN_PASSWORD_LENGTH}&ndash;{MAX_PASSWORD_LENGTH} characters.
              </span>
              {errors.adminPassword && <span className="err">{errors.adminPassword}</span>}
            </label>

            <button className="btn primary" type="submit" disabled={busy}>
              {busy ? 'Registering…' : 'Register clinic'}
            </button>

            <p className="auth-switch">
              Already have an account?{' '}
              <button type="button" className="link-btn" onClick={onBackToLogin}>
                Sign in
              </button>
            </p>
          </form>
        )}
      </div>
    </div>
  );
}
