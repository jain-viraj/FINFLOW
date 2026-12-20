import { useState } from 'react';
import { Pencil } from 'lucide-react';
import { ConfirmationModal } from '../components/ConfirmationModal';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useAuth } from '../hooks/useAuth';
import { errorMessage, privateRequest } from '../services/api';

export function Profile() {
  const { account, updateAccount } = useAuth();
  const [editing, setEditing] = useState(null);
  const [status, setStatus] = useState('');

  function saved(updated, message) {
    updateAccount(updated);
    setEditing(null);
    setStatus(message);
  }

  return <main className="workspace">
    <h1>Profile</h1>
    <p className="section-intro">Account details</p>
    {status && <p className="success-banner" role="status">{status}</p>}
    <dl className="profile-list">
      <div><dt>Full name</dt><dd>{account.fullName}</dd></div>
      <div><dt>Username</dt><dd>{account.username}</dd>
        <button type="button" className="secondary-button mt-2" onClick={() => setEditing('username')}>
          <Pencil size={15} />Edit username
        </button>
      </div>
      <div><dt>Email address</dt><dd>{account.email}</dd></div>
      <div><dt>Phone number</dt><dd>{account.phone}</dd>
        <button type="button" className="secondary-button mt-2" onClick={() => setEditing('phone')}>
          <Pencil size={15} />Edit phone number
        </button>
      </div>
    </dl>
    {editing && <ProfileEdit field={editing} account={account} close={() => setEditing(null)} saved={saved} />}
  </main>;
}

function ProfileEdit({ field, account, close, saved }) {
  const editingPhone = field === 'phone';
  const [value, setValue] = useState(account[field]);
  const [code, setCode] = useState('');
  const [verification, setVerification] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  async function run(action) {
    if (busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  function requestCode() {
    return run(async () => {
      await privateRequest({ url: '/profile/phone-change', method: 'POST', data: { phone: value } });
      setCode('');
      setVerification(true);
      setNotice('Code requested for your registered email.');
    });
  }

  function submit(event) {
    event.preventDefault();
    if (editingPhone && !verification) return requestCode();
    return run(async () => {
      const updated = await privateRequest(editingPhone
        ? { url: '/profile/phone-change/verify', method: 'POST', data: { otp: code } }
        : { url: '/profile/username', method: 'PATCH', data: { username: value } });
      saved(updated, editingPhone ? 'Phone number updated.' : 'Username updated.');
    });
  }

  return <ConfirmationModal title={editingPhone ? 'Change phone number' : 'Change username'} onClose={close} busy={busy}>
    <form className="auth-form" onSubmit={submit}>
      {editingPhone && verification ? <>
        <p className="section-intro">Check {account.email} for the six-digit code. It expires in five minutes.</p>
        <label className="field"><span>Verification code</span>
          <input required inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6}
            value={code} onChange={(event) => setCode(event.target.value)} />
        </label>
        <div className="page-actions">
          <button type="button" className="secondary-button" disabled={busy} onClick={requestCode}>Resend code</button>
          <button type="button" className="secondary-button" disabled={busy}
            onClick={() => { setVerification(false); setCode(''); setError(''); setNotice(''); }}>Edit new number</button>
        </div>
      </> : <>
        <label className="field"><span>{editingPhone ? 'New phone number' : 'New username'}</span>
          <input required type={editingPhone ? 'tel' : 'text'} autoComplete={editingPhone ? 'tel' : 'username'}
            pattern={editingPhone ? '[+][1-9][0-9]{7,14}' : '[A-Za-z0-9_.\\-]{3,32}'}
            maxLength={editingPhone ? 16 : 32}
            value={value} onChange={(event) => setValue(event.target.value)} />
        </label>
        {editingPhone && <p className="section-intro">Include the country code, for example +919876543210. We’ll email a verification code to your registered address.</p>}
      </>}
      {notice && <p className="success-banner" role="status">{notice}</p>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions">
        <button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
        <button type="submit" className="primary-button" disabled={busy || (!verification && value === account[field])}>
          {busy ? <LoadingSpinner label="Working…" /> : editingPhone ? (verification ? 'Verify and save' : 'Email me a code') : 'Save username'}
        </button>
      </div>
    </form>
  </ConfirmationModal>;
}
