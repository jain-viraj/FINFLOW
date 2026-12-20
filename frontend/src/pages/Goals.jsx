import { useState } from 'react';
import { History, Pencil, Plus, Target, Trash2 } from 'lucide-react';
import { ConfirmationModal } from '../components/ConfirmationModal';
import { GoalProgress } from '../components/GoalProgress';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useApiQuery } from '../hooks/useApiQuery';
import { errorMessage, privateRequest } from '../services/api';
import { CURRENCY_SYMBOL, currency, todayInIndia } from '../utils/finance';

const dateLabel = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC',
});

export function Goals() {
  const [modal, setModal] = useState(null);
  const [revision, setRevision] = useState(0);
  const [status, setStatus] = useState('');
  const result = useApiQuery('/goals', revision, false, true);
  const summary = useApiQuery('/dashboard', revision, false, true);
  const reload = () => setRevision((value) => value + 1);
  const close = () => setModal(null);

  function finish(message) {
    close();
    setStatus(message);
    reload();
  }

  return <main className="workspace">
    <div className="page-heading"><div><h1>Savings goals</h1>
      <p className="section-intro">Set targets, record contributions, and see how much to save each month.</p></div>
      <button className="primary-button" onClick={() => setModal({ mode: 'create' })}><Plus size={18} />Add goal</button>
    </div>
    {summary.data && <section className="data-panel panel-heading">
      <span>Available balance <strong>{currency.format(summary.data.availableBalance)}</strong></span>
      <span>Goal savings <strong>{currency.format(summary.data.goalSavings)}</strong></span>
    </section>}
    {status && <p className="success-banner" role="status">{status}</p>}
    {result.loading ? <div className="table-empty"><LoadingSpinner label="Loading goals…" /></div> :
      result.error ? <section className="data-panel"><p className="error-banner" role="alert">{result.error}</p>
        <button className="secondary-button" onClick={reload}>Retry</button></section> :
      !result.data.length ? <section className="overview-card"><span className="overview-icon"><Target size={25} /></span>
        <h2>No savings goals yet</h2><p>Add a goal with a target amount and a deadline to get started.</p></section> :
      <div className="budget-grid">{result.data.map((goal) => <section className="data-panel" key={goal.id}>
        <div className="panel-heading"><h2>{goal.name}</h2><div className="row-actions">
          <button onClick={() => setModal({ mode: 'history', goal })} aria-label={'Transfer history for ' + goal.name}><History size={17} /></button>
          <button onClick={() => setModal({ mode: 'edit', goal })} aria-label={'Edit ' + goal.name}><Pencil size={17} /></button>
          <button onClick={() => setModal({ mode: 'delete', goal })} aria-label={'Delete ' + goal.name}><Trash2 size={17} /></button>
        </div></div>
        {goal.description && <p className="section-intro">{goal.description}</p>}
        <p className="section-intro">{currency.format(goal.targetAmount)} by {dateLabel.format(new Date(goal.targetDate))}</p>
        <GoalProgress goal={goal} />
        <p className="section-intro">{goal.remaining <= 0 ? 'Goal reached' : goal.overdue ? 'Deadline passed' :
          currency.format(goal.monthlyRequired) + ' per month to reach your target'}</p>
        <div className="page-actions mt-3">
        <button className="secondary-button" onClick={() => setModal({ mode: 'contribute', goal })}>
          <Plus size={16} />Add contribution</button>
        <button className="secondary-button" disabled={goal.saved <= 0}
          onClick={() => setModal({ mode: 'withdraw', goal })}>Withdraw</button>
        </div>
      </section>)}</div>}
    {modal?.mode === 'history' ? <HistoryDialog goal={modal.goal} close={close} /> :
      modal && <GoalDialog {...modal} close={close} finish={finish} />}
  </main>;
}

function GoalDialog({ mode, goal, close, finish }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const removing = mode === 'delete';
  const withdrawing = mode === 'withdraw';
  const contributing = mode === 'contribute';
  const title = { withdraw: 'Withdraw from goal', create: 'Add goal', edit: 'Edit goal', delete: 'Delete goal?', contribute: 'Add contribution' };
  const confirmations = { withdraw: 'Withdrawal returned to available balance.', create: 'Goal added.', edit: 'Goal updated.', delete: 'Goal deleted.', contribute: 'Contribution recorded.' };
  const deadline = todayInIndia();

  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    const data = Object.fromEntries(new FormData(event.currentTarget));
    setBusy(true);
    setError('');
    try {
      const url = goal ? '/goals/' + goal.id : '/goals';
      const method = removing ? 'DELETE' : mode === 'edit' ? 'PUT' : 'POST';
      const suffix = withdrawing ? '/withdrawals' : contributing ? '/contributions' : '';
      await privateRequest({ method, url: url + suffix, data: removing ? undefined : data });
      finish(confirmations[mode]);
    } catch (failure) {
      setError(errorMessage(failure));
      setBusy(false);
    }
  }

  return <ConfirmationModal title={title[mode]} onClose={close} busy={busy}>
    <form className="auth-form" onSubmit={submit}>
      {removing ? <p>Delete “{goal.name}”? {currency.format(goal.saved)} will return to your available balance.</p> :
        withdrawing || contributing ? <>
          <p>{goal.name} · {currency.format(goal.saved)} saved</p>
          <p className="section-intro">{withdrawing ? 'Returns money to your available balance.' : 'Reserves money from your available balance.'}</p>
          <AmountField label={withdrawing ? 'Withdrawal amount (\u20B9)' : 'Contribution amount (\u20B9)'} name="amount" />
        </> : <>
          <label className="field"><span>Goal name</span><input name="name" required maxLength={120} defaultValue={goal?.name} /></label>
          <div className="form-grid">
            <AmountField label={`Target amount (${CURRENCY_SYMBOL})`} name="targetAmount" value={goal?.targetAmount} />
            <AmountField label={`Starting amount from available balance (${CURRENCY_SYMBOL})`} name="initialSaved" value={goal?.initialSaved ?? '0'} />
          </div>
          <label className="field"><span>Target date</span><input name="targetDate" required type="date"
            min={goal?.targetDate && goal.targetDate < deadline ? goal.targetDate : deadline}
            defaultValue={goal?.targetDate ?? deadline} /></label>
          <label className="field"><span>Description</span><textarea name="description" rows={3} maxLength={500}
            defaultValue={goal?.description} /></label>
        </>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions">
        <button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
        <button type="submit" className={'primary-button ' + (removing ? 'danger-button' : '')} disabled={busy}>
          {busy ? <LoadingSpinner label="Working…" /> : removing ? 'Delete goal' : withdrawing ? 'Withdraw' : contributing ? 'Record contribution' : 'Save goal'}
        </button>
      </div>
    </form>
  </ConfirmationModal>;
}

function AmountField({ label, name, value }) {
  return <label className="field"><span>{label}</span><input required name={name} inputMode="decimal"
    pattern="[0-9]{1,17}([.][0-9]{1,2})?" defaultValue={value} /></label>;
}

function HistoryDialog({ goal, close }) {
  const [attempt, setAttempt] = useState(0);
  const result = useApiQuery('/goals/' + goal.id + '/contributions', attempt);
  return <ConfirmationModal title="Recent goal transfers" onClose={close}>
    <p className="section-intro">{goal.name}</p>
    {result.loading ? <LoadingSpinner label="Loading contributions…" /> : result.error ?
      <div><p className="error-banner" role="alert">{result.error}</p>
        <button className="secondary-button" onClick={() => setAttempt((value) => value + 1)}>Retry</button></div> :
      !result.data.length ? <p className="table-empty">No contributions recorded.</p> :
      <ul className="notification-list">{result.data.map((record) => <li key={record.id}>
        <time dateTime={record.createdAt}>{dateLabel.format(new Date(record.createdAt))}</time>
        <strong>{record.amount > 0 ? 'To goal' : 'From goal'} · {currency.format(Math.abs(record.amount))}</strong>
      </li>)}</ul>}
  </ConfirmationModal>;
}
