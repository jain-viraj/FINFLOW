import { useState } from 'react';
import { Plus, Upload } from 'lucide-react';
import { ConfirmationModal } from '../components/ConfirmationModal';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { TransactionCsvImport } from '../components/TransactionCsvImport';
import { TransactionTable } from '../components/TransactionTable';
import { useApiQuery } from '../hooks/useApiQuery';
import { errorMessage, privateRequest } from '../services/api';
import { CURRENCY_SYMBOL, currency, paymentMethods, todayInIndia } from '../utils/finance';

const filters = { page: 0, size: 15, sort: 'date', direction: 'desc', query: '', type: '', classification: '', category: '', from: '', to: '' };

function CategorySelect({ categories, ...props }) {
  return <select {...props}>
    <option value="">{props.required ? 'Select a category' : 'All categories'}</option>
    {categories.map(({ code, name }) => <option key={code} value={code}>{code === 'OTHER' ? 'Miscellaneous' : name}</option>)}
  </select>;
}

export function Transactions() {
  const [filter, setFilter] = useState(filters);
  const [draftSearch, setDraftSearch] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [modal, setModal] = useState(null);
  const [outcome, setOutcome] = useState('');
  const [recategorizing, setRecategorizing] = useState(false);
  const [categoryError, setCategoryError] = useState('');
  const categories = useApiQuery('/transactions/categories', refresh);
  const query = new URLSearchParams(Object.entries(filter).filter(([, value]) => value !== ''));
  const result = useApiQuery('/transactions?' + query, refresh);

  function change(name, value) {
    setFilter((current) => ({ ...current, [name]: value, page: name === 'page' ? value : 0 }));
  }

  function finish(message) {
    setOutcome(message);
    setModal(null);
    setFilter((current) => ({ ...current, page: 0 }));
    setRefresh((current) => current + 1);
  }

  async function recategorize() {
    setRecategorizing(true);
    setCategoryError('');
    try {
      const { updated } = await privateRequest({ url: '/transactions/recategorize', method: 'POST', timeout: 45000 });
      finish(`${updated} miscellaneous transactions categorized. Uncertain transactions remain available for review.`);
    } catch (failure) {
      setCategoryError(errorMessage(failure));
    } finally {
      setRecategorizing(false);
    }
  }

  return <main className="workspace">
    <div className="page-heading"><div><h1>Transactions</h1>
      <p className="section-intro">Track your income and spending.</p></div>
      <div className="page-actions">
      <button className="secondary-button" onClick={recategorize} disabled={recategorizing}>
        {recategorizing ? 'Categorizing...' : 'Categorize miscellaneous'}
      </button>
      <button className="secondary-button" onClick={() => setModal({ mode: 'transfers' })}>Goal transfers</button>
      <button className="secondary-button" onClick={() => { setOutcome(''); setModal({ mode: 'import' }); }}>
        <Upload size={18} /> Import statement
      </button>
      <button className="primary-button" onClick={() => setModal({ mode: 'create' })}
        disabled={!categories.data}><Plus size={19} /> Add transaction</button>
      </div>
    </div>
    {outcome && <p className="success-banner" role="status">{outcome}</p>}
    {categoryError && <p className="error-banner" role="alert">{categoryError}</p>}
    {categories.error && <div className="error-banner row-actions" role="alert">{categories.error}
      <button type="button" onClick={() => setRefresh((current) => current + 1)}>Retry</button></div>}
    <section className="data-panel">
      <form className="transaction-filters" onSubmit={(event) => { event.preventDefault(); change('query', draftSearch); }}>
        <label className="field"><span>Search</span><input value={draftSearch} maxLength={120}
          onChange={(event) => setDraftSearch(event.target.value)} placeholder="Description or notes" /></label>
        <button className="secondary-button" type="submit">Search</button>
        <label className="field"><span>Type</span><select value={filter.classification || filter.type} onChange={(event) => {
          const value = event.target.value;
          setFilter(current => ({ ...current, page: 0, type: ['INCOME', 'EXPENSE'].includes(value) ? value : '',
            classification: ['TRANSFER', 'REFUND'].includes(value) ? value : '' }));
        }}>
          <option value="">All types</option><option value="INCOME">Income</option><option value="EXPENSE">Expense</option>
          <option value="REFUND">Refund</option><option value="TRANSFER">Transfer</option>
        </select></label>
        <label className="field"><span>Category</span><CategorySelect categories={categories.data ?? []} value={filter.category}
          onChange={(event) => change('category', event.target.value)} /></label>
        <label className="field"><span>From</span><input type="date" value={filter.from} max={filter.to || undefined}
          onChange={(event) => change('from', event.target.value)} /></label>
        <label className="field"><span>To</span><input type="date" value={filter.to} min={filter.from || undefined}
          onChange={(event) => change('to', event.target.value)} /></label>
        <label className="field"><span>Sort by</span><select value={filter.sort} onChange={(event) => change('sort', event.target.value)}>
          <option value="date">Date</option><option value="amount">Amount</option><option value="description">Description</option>
        </select></label>
        <label className="field"><span>Order</span><select value={filter.direction} onChange={(event) => change('direction', event.target.value)}>
          <option value="desc">Descending</option><option value="asc">Ascending</option>
        </select></label>
        <button className="secondary-button" type="button" onClick={() => { setDraftSearch(''); setFilter(filters); }}>Clear filters</button>
      </form>
      {result.error ? <div className="error-banner row-actions" role="alert">{result.error}
        <button type="button" onClick={() => setRefresh((current) => current + 1)}>Retry</button></div> :
        result.loading ? <div className="table-empty"><LoadingSpinner label="Loading transactions..." /></div> :
          <>
            <TransactionTable items={result.data.items} onEdit={(row) => setModal({ mode: 'edit', row })}
              onDelete={(row) => setModal({ mode: 'delete', row })} />
            {result.data.totalPages > 1 && <div className="pagination">
              <button className="secondary-button" disabled={filter.page === 0} onClick={() => change('page', filter.page - 1)}>Previous</button>
              <span>Page {filter.page + 1} of {result.data.totalPages}</span>
              <button className="secondary-button" disabled={filter.page + 1 >= result.data.totalPages}
                onClick={() => change('page', filter.page + 1)}>Next</button>
            </div>}
          </>}
    </section>
    {modal?.mode === 'import' && <TransactionCsvImport categories={categories.data ?? []} close={() => setModal(null)} finish={finish} />}
    {modal?.mode === 'transfers' && <TransferHistory close={() => setModal(null)} />}
    {modal && !['import', 'transfers'].includes(modal.mode) && <EditTransaction {...modal} categories={categories.data ?? []}
      close={() => setModal(null)} finish={finish} />}
  </main>;
}

function EditTransaction({ mode, row, categories, close, finish }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const removing = mode === 'delete';
  const [selectedCategory, setSelectedCategory] = useState(row?.category.code ?? '');
  const [learn, setLearn] = useState(false);
  const [applyExisting, setApplyExisting] = useState(false);
  const canLearn = row && (selectedCategory !== row.category.code || row.needsReview) && !['OTHER','TRANSFER'].includes(selectedCategory)
    && row.normalizedMerchant !== '' && row.classification !== 'TRANSFER';

  async function save(event) {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    setError('');
    const data = removing ? undefined : Object.fromEntries(new FormData(event.currentTarget));
    try {
      await privateRequest({
        url: row ? '/transactions/' + row.id : '/transactions',
        method: removing ? 'DELETE' : row ? 'PUT' : 'POST',
        data,
      });
      if (!removing && row && canLearn && learn) {
        const result = await privateRequest({ url: '/transactions/' + row.id + '/category-rule', method: 'POST',
          data: { applyToExisting: applyExisting } });
        finish(`Transaction updated. Merchant rule saved.${result.updated ? ' ' + result.updated + ' miscellaneous transactions updated.' : ''}`);
        return;
      }
      finish(removing ? 'Transaction deleted.' : row ? 'Transaction updated.' : 'Transaction added.');
    } catch (failure) {
      setError(errorMessage(failure));
      setBusy(false);
    }
  }

  return <ConfirmationModal title={removing ? 'Delete transaction?' : row ? 'Edit transaction' : 'Add transaction'} onClose={close} busy={busy}>
    <form className="auth-form" onSubmit={save}>
      {removing ? <p className="section-intro">Delete “{row.description}” from your history?</p> : <>
        <label className="field"><span>Description</span><input required name="description" maxLength={200} defaultValue={row?.description} /></label>
        <div className="form-grid">
          <label className="field"><span>Type</span><select name="type" defaultValue={row?.type ?? 'EXPENSE'}>
            <option value="EXPENSE">Expense</option><option value="INCOME">Income</option>
          </select></label>
          <label className="field"><span>Amount ({CURRENCY_SYMBOL})</span><input required name="amount" inputMode="decimal"
            pattern="[0-9]{1,17}([.][0-9]{1,2})?" defaultValue={row?.amount} /></label>
          <label className="field"><span>Category</span><CategorySelect name="category" required categories={categories}
            value={selectedCategory} onChange={event => { setSelectedCategory(event.target.value); setLearn(false); setApplyExisting(false); }} /></label>
          <label className="field"><span>Payment method</span><select name="paymentMethod" defaultValue={row?.paymentMethod ?? 'UPI'}>
            {Object.entries(paymentMethods).map(([code, name]) => <option key={code} value={code}>{name}</option>)}
          </select></label>
        </div>
        {canLearn && <div className="auth-form">
          <label className="row-actions"><input type="checkbox" checked={learn} onChange={event => setLearn(event.target.checked)} />
            Apply to future transactions from {row.normalizedMerchant || 'this merchant'}</label>
          {learn && <label className="row-actions"><input type="checkbox" checked={applyExisting} onChange={event => setApplyExisting(event.target.checked)} />
            Also update matching Miscellaneous transactions</label>}
        </div>}
        <label className="field"><span>Date</span><input required name="transactionDate" type="date"
          max={todayInIndia()} defaultValue={row?.transactionDate ?? todayInIndia()} /></label>
        <label className="field"><span>Notes</span><textarea name="notes" maxLength={1000} rows={3} defaultValue={row?.notes} /></label>
      </>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions">
        <button className="secondary-button" type="button" disabled={busy} onClick={close}>Cancel</button>
        <button className={removing ? 'primary-button danger-button' : 'primary-button'} type="submit" disabled={busy}>
          {busy ? <LoadingSpinner label="Working..." /> : removing ? 'Delete transaction' : 'Save transaction'}</button>
      </div>
    </form>
  </ConfirmationModal>;
}

function TransferHistory({ close }) {
  const [page, setPage] = useState(0);
  const result = useApiQuery('/goals/transfers?page=' + page);
  const labels = { OPENING: 'Starting amount', ADJUSTMENT: 'Adjustment', RELEASE: 'Goal deleted',
    WITHDRAWAL: 'Withdrawal', CONTRIBUTION: 'Contribution' };
  return <ConfirmationModal title="Goal transfers" onClose={close}>
    <p className="section-intro">Amounts show the change to your available balance.</p>
    {result.loading ? <LoadingSpinner label="Loading transfers..." /> : result.error ?
      <p role="alert" className="error-banner">{result.error}</p> : <>
        {!result.data.length && <p className="table-empty">No transfers on this page.</p>}
        <ul className="notification-list">{result.data.map((row) => <li key={row.id}>
          <div><strong>{row.goalName}</strong>
            <p>{labels[row.kind]} · {new Date(row.createdAt).toLocaleDateString('en-IN', { timeZone: 'Asia/Kolkata' })}</p>
          </div>
          <strong>{row.amount < 0 ? '+' : ''}{currency.format(-row.amount)}</strong>
        </li>)}</ul>
        {(page > 0 || result.data.length === 50) && <div className="pagination">
          <button className="secondary-button" disabled={!page} onClick={() => setPage(page - 1)}>Previous</button>
          <button className="secondary-button" disabled={result.data.length < 50} onClick={() => setPage(page + 1)}>Next</button>
        </div>}
      </>}
  </ConfirmationModal>;
}
