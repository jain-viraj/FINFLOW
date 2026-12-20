import { useState } from 'react';
import { Pencil, Plus, Trash2 } from 'lucide-react';
import { BudgetProgress } from '../components/BudgetProgress';
import { ConfirmationModal } from '../components/ConfirmationModal';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useApiQuery } from '../hooks/useApiQuery';
import { errorMessage, privateRequest } from '../services/api';
import { CURRENCY_SYMBOL, currency, todayInIndia } from '../utils/finance';

export function Budgets() {
  const [month, setMonth] = useState(todayInIndia().slice(0, 7));
  const [revision, setRevision] = useState(0);
  const [modal, setModal] = useState(null);
  const [status, setStatus] = useState('');
  const categories = useApiQuery('/transactions/categories', revision);
  const result = useApiQuery('/budgets?month=' + month, revision);
  const error = categories.error || result.error;

  const reload = () => setRevision((value) => value + 1);
  function finish(message) {
    setStatus(message);
    setModal(null);
    reload();
  }

  return <main className="workspace">
    <div className="page-heading"><div><h1>Budgets</h1>
      <p className="section-intro">Set a monthly spending limit for each category.</p></div>
      <div className="page-actions">
        <label className="field"><span className="sr-only">Budget month</span>
          <input type="month" value={month} onChange={(event) => { if (event.target.value) setMonth(event.target.value); }} />
        </label>
        <button className="primary-button" disabled={!categories.data || !result.data}
          onClick={() => setModal({ mode: 'create' })}><Plus size={18} />Add budget</button>
      </div>
    </div>
    {status && <p className="success-banner" role="status">{status}</p>}
    {error ? <div className="data-panel"><p className="error-banner" role="alert">{error}</p>
      <button className="secondary-button" onClick={reload}>Retry</button></div> :
      result.loading ? <div className="table-empty"><LoadingSpinner label="Loading budgets…" /></div> :
        !result.data.length ? <section className="overview-card"><h2>No budgets for this month</h2>
          <p>Choose a category and add a spending limit for this month.</p></section> :
          <div className="budget-grid">{result.data.map((item) => <section className="data-panel" key={item.id}>
            <div className="panel-heading"><h2>{item.category.name}</h2><div className="row-actions">
              <button onClick={() => setModal({ mode: 'edit', item })} aria-label={'Edit ' + item.category.name}><Pencil size={17} /></button>
              <button onClick={() => setModal({ mode: 'delete', item })} aria-label={'Delete ' + item.category.name}><Trash2 size={17} /></button>
            </div></div>
            <p className="section-intro">Limit {currency.format(item.amount)}</p>
            <BudgetProgress budget={item} />
            {Number(item.committed) > 0 && <p className="section-intro">Unpaid committed spending {currency.format(item.committed)}</p>}
            <p className="section-intro">Previous month spent {currency.format(item.previousMonthSpent)}</p>
          </section>)}</div>}
    {modal && <BudgetDialog {...modal} month={month} finish={finish} close={() => setModal(null)}
      categories={(categories.data ?? []).filter((item) => !result.data?.some((existing) => existing.category.code === item.code))} />}
  </main>;
}

function BudgetDialog({ mode, item, month, categories, close, finish }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const removing = mode === 'delete';

  async function submit(event) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    try {
      if (removing) {
        await privateRequest({ method: 'DELETE', url: '/budgets/' + item.id });
      } else {
        await privateRequest({ method: 'PUT', url: '/budgets',
          data: { month, category: item?.category.code ?? fields.get('category'), amount: fields.get('amount') } });
      }
      finish(removing ? 'Budget deleted.' : 'Budget saved.');
    } catch (failure) {
      setError(errorMessage(failure));
      setBusy(false);
    }
  }

  return <ConfirmationModal title={removing ? 'Delete budget?' : item ? 'Edit budget' : 'Add budget'} onClose={close} busy={busy}>
    <form className="auth-form" onSubmit={submit}>
      {removing ? <p>Delete the {item.category.name} budget for {month}?</p> : <>
        {item ? <p>{item.category.name} · {month}</p> :
          <label className="field"><span>Category</span><select required name="category" defaultValue="">
            <option value="">Select a category</option>
            {categories.map(({ code, name }) => <option key={code} value={code}>{name}</option>)}
          </select></label>}
        <label className="field"><span>Monthly limit ({CURRENCY_SYMBOL})</span><input required name="amount" inputMode="decimal"
          pattern="[0-9]{1,17}([.][0-9]{1,2})?" defaultValue={item?.amount} /></label>
      </>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions"><button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
        <button type="submit" className={'primary-button ' + (removing ? 'danger-button' : '')} disabled={busy}>
          {busy ? <LoadingSpinner label="Working…" /> : removing ? 'Delete budget' : 'Save budget'}
        </button></div>
    </form>
  </ConfirmationModal>;
}
