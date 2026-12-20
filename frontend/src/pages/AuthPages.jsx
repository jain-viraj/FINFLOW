import { useRef, useState } from 'react';
import { ArrowRight } from 'lucide-react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useAuth } from '../hooks/useAuth';
import { applySession, authPost, errorMessage } from '../services/api';

const fields = {
  fullName: { label: 'Full name', autoComplete: 'name', maxLength: 120 },
  username: { label: 'Username', autoComplete: 'username', pattern: '[A-Za-z0-9_.\\-]{3,32}' },
  email: { label: 'Email address', type: 'email', autoComplete: 'email', maxLength: 254 },
  identifier: { label: 'Username or email', autoComplete: 'username', maxLength: 254 },
  phone: { label: 'Phone number', type: 'tel', autoComplete: 'tel', placeholder: '+919876543210', pattern: '[+][1-9][0-9]{7,14}' },
  password: { label: 'Password', type: 'password', autoComplete: 'new-password', minLength: 12, maxLength: 72 },
  confirmPassword: { label: 'Confirm password', type: 'password', autoComplete: 'new-password', maxLength: 72 },
  otp: { label: 'Six-digit code', inputMode: 'numeric', autoComplete: 'one-time-code', pattern: '[0-9]{6}', maxLength: 6 },
};

function AuthForm({ title, subtitle, names, submitLabel, onSubmit, children, loginPassword = false }) {
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const [serverFields, setServerFields] = useState({});
  const inFlight = useRef(false);

  async function submit(event) {
    event.preventDefault();
    if (inFlight.current) return;
    inFlight.current = true;
    const values = Object.fromEntries(new FormData(event.currentTarget));
    setBusy(true);
    setMessage('');
    setServerFields({});
    try {
      await onSubmit(values);
    } catch (error) {
      setMessage(errorMessage(error));
      setServerFields(error?.response?.data?.fields ?? {});
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  return <div className="auth-form-wrap">
    <h1>{title}</h1>
    <p className="section-intro">{subtitle}</p>
    <form className="auth-form" onSubmit={submit}>
      {names.map((name) => {
        const { label, ...input } = fields[name];
        if (loginPassword && name === 'password') {
          input.autoComplete = 'current-password';
          delete input.minLength;
        }
        return <label key={name} className="field">
          <span>{label}</span>
          <input name={name} {...input} required aria-invalid={Boolean(serverFields[name])} />
        </label>;
      })}
      {message && <p className="error-banner" role="alert">{message}</p>}
      <button className="primary-button" disabled={busy} type="submit">
        {busy ? <LoadingSpinner label="Working…" /> : <>{submitLabel}<ArrowRight size={18} /></>}
      </button>
    </form>
    {children}
  </div>;
}

export function Login() {
  const auth = useAuth();
  const navigate = useNavigate();
  const { state } = useLocation();
  if (auth.account) return <Navigate to="/dashboard" replace />;
  return <AuthForm title="Welcome back" subtitle="Sign in to your FINFLOW account."
    names={['identifier', 'password']} loginPassword submitLabel="Sign in"
    onSubmit={async (data) => {
      await auth.signIn('login', data);
      navigate('/dashboard', { replace: true });
    }}>
    {state?.passwordReset && <p className="success-banner" role="status">Password updated. Sign in with your new password.</p>}
    <div className="auth-footer"><Link to="/forgot-password">Forgot password?</Link><Link to="/register">Create an account</Link></div>
  </AuthForm>;
}

export function Register() {
  const auth = useAuth();
  const navigate = useNavigate();
  if (auth.account) return <Navigate to="/dashboard" replace />;
  return <AuthForm title="Create your account" subtitle="Set up your personal finance workspace."
    names={['fullName', 'username', 'email', 'phone', 'password', 'confirmPassword']} submitLabel="Create account"
    onSubmit={async (data) => {
      await auth.signIn('register', data);
      navigate('/dashboard', { replace: true });
    }}>
    <p className="auth-footer">Already registered? <Link to="/login">Sign in</Link></p>
  </AuthForm>;
}

export function ForgotPassword({ recovery }) {
  const navigate = useNavigate();
  return <AuthForm title="Reset your password" subtitle="Enter the email address registered with your FINFLOW account."
    names={['email']} submitLabel="Email me a code"
    onSubmit={async (data) => {
      await authPost('forgot-password', data);
      recovery.current = { ...data, sentAt: Date.now() };
      navigate('/verify-otp');
    }}>
    <p className="auth-footer"><Link to="/login">Back to sign in</Link></p>
  </AuthForm>;
}

export function VerifyOtp({ recovery }) {
  const navigate = useNavigate();
  const [message, setMessage] = useState('');
  const [resending, setResending] = useState(false);
  if (!recovery.current) return <Navigate to="/forgot-password" replace />;
  const request = recovery.current;
  const destination = { email: request.email };

  async function resend() {
    if (Date.now() - request.sentAt < 60000) {
      setMessage('Wait one minute between code requests.');
      return;
    }
    setResending(true);
    try {
      await authPost('forgot-password', destination);
      request.sentAt = Date.now();
      setMessage('If the address is registered, a new code was requested.');
    } catch (error) {
      setMessage(errorMessage(error));
    } finally {
      setResending(false);
    }
  }

  return <AuthForm title="Verify your email" subtitle="If the address is registered, check your inbox for a six-digit code. It expires in five minutes."
    names={['otp']} submitLabel="Verify code" onSubmit={async (data) => {
      const grant = await authPost('verify-otp', { ...destination, ...data });
      recovery.current = grant;
      navigate('/reset-password');
    }}>
    <div className="auth-footer"><button type="button" disabled={resending} onClick={resend}>Resend code</button>
      <Link to="/forgot-password">Use a different email</Link></div>
    {message && <p className="section-intro" role="status">{message}</p>}
  </AuthForm>;
}

export function ResetPassword({ recovery }) {
  const navigate = useNavigate();
  const token = recovery.current?.resetToken;
  if (!token) return <Navigate to="/forgot-password" replace />;
  return <AuthForm title="Choose a new password" subtitle="Use at least 12 characters."
    names={['password', 'confirmPassword']} submitLabel="Update password" onSubmit={async (data) => {
      await authPost('reset-password', { ...data, resetToken: token });
      applySession(null);
      recovery.current = null;
      navigate('/login', { replace: true, state: { passwordReset: true } });
    }} />;
}
