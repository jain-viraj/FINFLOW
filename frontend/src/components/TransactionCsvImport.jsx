import { useMemo, useState } from 'react';
import { ConfirmationModal } from './ConfirmationModal';
import { errorMessage, privateRequest } from '../services/api';
import {
  normalizeStatement, parseStatement, suggestColumns,
  suggestStatementAmountMode, suggestStatementDateOrder,
} from '../utils/statementCsv';

const delimiters = { ',': 'Comma', ';': 'Semicolon', '\t': 'Tab', '|': 'Pipe' };
const modes = {
  split: ['debit', 'credit'],
  direction: ['amount', 'direction'],
  marker: ['amount'],
  negativeExpense: ['amount'],
  negativeIncome: ['amount'],
};
const columnLabels = {
  date: 'Transaction date', description: 'Description', debit: 'Debit / withdrawal', credit: 'Credit / deposit',
  amount: 'Amount', direction: 'Debit / credit indicator', notes: 'Reference or notes (optional)',
};

function inspect(text) {
  let best = { score: -1, delimiter: ',', header: 1 };
  for (const delimiter of Object.keys(delimiters)) {
    let parsed;
    try {
      parsed = parseStatement(text, delimiter, 50);
    } catch {
      continue;
    }
    parsed.forEach((row, index) => {
      const columns = suggestColumns(row);
      const score = Object.values(columns).filter(Boolean).length;
      if (row.length > 1 && score > best.score) best = { score, delimiter, header: index + 1 };
    });
  }
  return best;
}

function dataRows(rows, first, last) {
  return rows.slice(first - 1, last)
    .map((cells, index) => ({ cells, number: first + index }))
    .filter(({ cells }) => cells.some(Boolean));
}

export function TransactionCsvImport({ close, finish, categories = [] }) {
  const [text, setText] = useState('');
  const [fileFormat, setFileFormat] = useState('');
  const [importId, setImportId] = useState(null);
  const [warnings, setWarnings] = useState([]);
  const [delimiter, setDelimiter] = useState(',');
  const [header, setHeader] = useState(1);
  const [first, setFirst] = useState('');
  const [last, setLast] = useState('');
  const [mapping, setMapping] = useState({});
  const [selectedMode, setSelectedMode] = useState('');
  const [order, setOrder] = useState('');
  const [showSettings, setShowSettings] = useState(false);
  const [needsDate, setNeedsDate] = useState(false);
  const [preview, setPreview] = useState(null);
  const [reviewOnly, setReviewOnly] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const { rows, parseError } = useMemo(() => {
    try {
      return { rows: text ? parseStatement(text, delimiter) : [], parseError: '' };
    } catch (failure) {
      return { rows: [], parseError: failure.message };
    }
  }, [text, delimiter]);

  const headers = rows[Number(header) - 1] ?? [];
  const defaults = suggestColumns(headers);
  const columns = { ...defaults, ...mapping };
  const mode = selectedMode || (defaults.debit && defaults.credit ? 'split' :
    defaults.amount && defaults.direction ? 'direction' : '');
  const keys = ['date', 'description', ...(modes[mode] ?? []), 'notes'];

  function reconfigure() {
    setMapping({});
    setSelectedMode('');
    setFirst('');
    setLast('');
    setError('');
  }

  async function readFile(event) {
    const file = event.target.files[0];
    if (importId) privateRequest({method:"DELETE", url:"/imports/" + importId}).catch(() => {});
    setImportId(null); setWarnings([]);
    setText('');
    setOrder('');
    setPreview(null);
    setShowSettings(false);
    setNeedsDate(false);
    reconfigure();
    if (!file) return;
    setFileFormat(file.name.split('.').at(-1).toLowerCase());
    if (!/\.(csv|xlsx|xls|pdf)$/i.test(file.name)) {
      setError('Choose a CSV, Excel or PDF file.');
      return;
    }

    setBusy(true);
    try {
      const upload = new FormData(); upload.append("file", file);
      const parsedFile = /\.csv$/i.test(file.name) ? null : await privateRequest({method:"POST", url:"/imports", data:upload, timeout:60000});
      if (parsedFile) { setImportId(parsedFile.importId); setWarnings(parsedFile.warnings || []); }
      const bytes = /\.csv$/i.test(file.name) ? await file.arrayBuffer() : new TextEncoder().encode(parsedFile.rows.map(row => row.map(cell => '"' + String(cell).replaceAll('"', '""') + '"').join(',')).join('\n')).buffer;
      const start = new Uint8Array(bytes, 0, Math.min(2, bytes.byteLength));
      const encoding = start[0] === 255 && start[1] === 254 ? 'utf-16le' :
        start[0] === 254 && start[1] === 255 ? 'utf-16be' : 'utf-8';
      const content = new TextDecoder(encoding, { fatal: true }).decode(bytes);
      if (!content.trim() || content.includes('\0')) throw new Error('The CSV is empty or uses an unsupported encoding.');
      const detected = inspect(content);
      setDelimiter(detected.delimiter);
      setHeader(detected.header);
      setText(content);
      const parsed = parseStatement(content, detected.delimiter);
      const heading = parsed[detected.header - 1] ?? [];
      const suggested = suggestColumns(heading);
      const source = dataRows(parsed, detected.header + 1);
      const detectedMode = suggestStatementAmountMode(suggested, source);
      const detectedOrder = suggestStatementDateOrder(source, suggested.date);
      setSelectedMode(detectedMode);
      setOrder(detectedOrder);

      if (!source.length || source.length > 1000 || !detectedMode || !suggested.date || !suggested.description) {
        setShowSettings(true);
        if (source.length > 1000) setError('This file contains more than 1,000 transactions. Choose a row range to preview.');
        else setError('FINFLOW needs a few details to read this statement.');
      } else if (!detectedOrder) {
        setNeedsDate(true);
      } else {
        await categorizePreview(normalizeStatement(source, suggested, detectedMode, detectedOrder, heading.length));
      }
    } catch (failure) {
      setError(failure.response ? errorMessage(failure) : failure instanceof TypeError ? 'Check the statement encoding and try again.' : failure.message);
    } finally {
      setBusy(false);
    }
  }

  async function review(event) {
    event.preventDefault();
    setError('');
    const chosen = keys.map((key) => columns[key]).filter(Boolean);
    if (new Set(chosen).size !== chosen.length) {
      setError('Choose a different column for each field.');
      return;
    }
    const firstRow = first ? Number(first) : Number(header) + 1;
    const source = dataRows(rows, firstRow, last ? Number(last) : rows.length);
    if (!source.length || source.length > 1000) {
      setError('Select a range containing 1 to 1,000 nonblank transaction rows.');
      return;
    }
    setBusy(true);
    try { await categorizePreview(normalizeStatement(source, columns, mode, order, headers.length)); }
    finally { setBusy(false); }
  }

  async function save() {
    if (preview.some(row => row.decision?.paymentMatches?.length && !row.decision.paymentMatches[0].confident && row.paymentMatch === undefined)) {
      setError('Confirm each possible tracked payment match, or choose to import it separately.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const paymentMatches = Object.fromEntries(preview.flatMap((row, index) => row.paymentMatch === undefined ? [] : [[index, row.paymentMatch]]));
      const result = await privateRequest({
        method: 'POST', url: importId ? '/imports/' + importId + '/confirm' : '/transactions/import', data: { rows: preview.map((row) => row.input), paymentMatches }, timeout:100000,
      });
      finish(`Imported ${result.imported} transactions. ${result.categorized ?? 0} categorized, ${result.miscellaneous ?? 0} in Miscellaneous.${result.duplicates ? ' ' + result.duplicates + ' duplicates skipped.' : ''}${preview.some(row => row.decision?.suggestRecurring) ? ' Review recurring-payment suggestions in Bills & EMIs.' : ''}`);
    } catch (failure) {
      if (failure.response?.status === 409 && /already been imported/i.test(errorMessage(failure))) {
        finish('This statement was already imported. No duplicate transactions were added.');
        return;
      }
      setError(errorMessage(failure));
      setBusy(false);
    }
  }

  const invalid = preview?.filter((row) => row.error).length ?? 0;
  const miscellaneous = preview?.filter((row) => row.input?.category === 'OTHER').length ?? 0;
  const dateOrder = <label className="field"><span>Which date format does your statement use?</span>
    <select required value={order} onChange={(event) => setOrder(event.target.value)}>
      <option value="">Choose a date format</option><option value="DMY">Day first (31/12/2026)</option>
      <option value="MDY">Month first (12/31/2026)</option><option value="YMD">Year first (2026-12-31)</option>
    </select>
  </label>;

  async function categorizePreview(normalized) {
    setReviewOnly(false);
    const valid = normalized.filter(row => row.input);
    if (!valid.length) { setPreview(normalized); return; }
    try {
      const decisions = await privateRequest({
        method: 'POST', url: '/transactions/import/preview', data: { rows: valid.map(row => row.input) }, timeout: 100000,
      });
      let index = 0;
      setPreview(normalized.map(row => {
        if (!row.input) return row;
        const decision = decisions[index++];
        return { ...row, decision, input: { ...row.input, category: decision.category } };
      }));
    } catch (failure) {
      setError('Automatic preview categories are temporarily unavailable. FINFLOW will categorize the transactions when you save.');
      setPreview(normalized.map(row => row.input ? { ...row, decision: {category:'OTHER',source:'DEFAULT',classification:'NORMAL',needsReview:true} } : row));
    }
  }

  const categoryName = code => code === 'OTHER' ? 'Miscellaneous' :
    (categories.find(category => category.code === code)?.name || code.toLowerCase().replaceAll('_', ' '));
  const sourceName = source => ({ SYSTEM_RULE: 'Rule', USER_RULE: 'Learned', LLM: 'AI', DEFAULT: 'Default' })[source] || 'Default';

  function openSettings() {
    setPreview(null);
    setShowSettings(true);
    setError('');
  }
  function discard() { if (importId) privateRequest({method:"DELETE",url:"/imports/"+importId}).catch(() => {}); close(); }
  return <ConfirmationModal title="Import bank statement" onClose={discard} busy={busy} wide={!!preview}>
    {preview ? <div className="auth-form">
      <p role="status">{preview.length} rows in preview{invalid ? ' | ' + invalid + ' need data correction' : ''}.</p>
      <p className="section-intro">Categories are assigned automatically. Check the transaction details before saving.</p>
      {warnings.map(warning => <p className="section-intro" key={warning}>{warning}</p>)}
      {fileFormat === 'pdf' && <p className="section-intro">Verify this PDF import against your statement.</p>}
      <p className="section-intro">{preview.length - invalid - miscellaneous} categorized, {miscellaneous} in Miscellaneous. You can edit categories after import.</p>
      <label className="row-actions"><input type="checkbox" checked={reviewOnly} onChange={event => setReviewOnly(event.target.checked)} /> Needs review only</label>
      <div className="csv-preview" tabIndex={0} aria-label="Transaction import preview">
        <table className="transaction-table">
          <thead><tr>{['Row', 'Date', 'Description', 'Type', 'Amount (INR)', 'Category', 'Source'].map((label) => <th key={label} scope="col">{label}</th>)}</tr></thead>
          <tbody>{preview.filter(row => !reviewOnly || row.error || row.decision?.needsReview).map(({ number, input, decision, paymentMatch, error: rowError }) => <tr key={number}><td>{number}</td>
            {rowError ? <td colSpan={6}>{rowError}</td> : <>
              <td>{input.transactionDate}</td><td>{input.description}</td>
              <td>{decision?.classification === 'TRANSFER' ? 'Transfer' : decision?.classification === 'REFUND' ? 'Refund' : input.type === 'INCOME' ? 'Income' : 'Expense'}</td><td className="amount">{input.amount}</td>
              <td>{categoryName(input.category)}{decision?.needsReview && <small className="row-note">Needs review</small>}</td>
              <td>{sourceName(decision?.source)}
                {decision?.paymentMatches?.length > 0 && <label className="field"><span>{decision.paymentMatches[0].confident ? 'Matched tracked payment' : 'Possible payment match'}</span>
                  <select aria-label={'Payment match for row ' + number} value={paymentMatch ?? (decision.paymentMatches[0].confident ? decision.paymentMatches[0].occurrenceId : '')}
                    onChange={event => setPreview(rows => rows.map(row => row.number === number ? { ...row, paymentMatch: event.target.value === '' ? undefined : Number(event.target.value) } : row))}>
                    <option value="">Choose a match</option><option value="0">Import separately</option>
                    {decision.paymentMatches.map(match => <option key={match.occurrenceId} value={match.occurrenceId}>{match.name} · {match.dueDate}</option>)}
                  </select></label>}
                {decision?.suggestRecurring && <small className="row-note">Recurring-payment suggestion</small>}
              </td>
            </>}</tr>)}</tbody>
        </table>
      </div>
      {invalid > 0 && <p className="error-banner">Adjust the mapping or correct the indicated rows in the file and select it again.</p>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions">
        <button className="secondary-button" type="button" disabled={busy} onClick={openSettings}>Adjust import settings</button>
        <button className="primary-button" type="button" disabled={busy || invalid > 0} onClick={save}>
          {busy ? 'Importing...' : `Import ${preview.length} transactions`}
        </button>
      </div>
    </div> : <form className="auth-form" onSubmit={review}>
      <label className="field"><span>Bank statement</span><input type="file" accept=".csv,.xlsx,.xls,.pdf" onChange={readFile} disabled={busy} /></label>
      {!text && <p className="section-intro">Choose an INR bank statement to see a preview before importing.</p>}
      {text && needsDate && !showSettings && <>
        <p className="section-intro">The dates could be read more than one way. Choose the format shown in your statement.</p>
        {dateOrder}
      </>}
      {text && showSettings && <>
        <div className="form-grid">
          <label className="field"><span>Column separator</span><select value={delimiter} onChange={(event) => {
            setDelimiter(event.target.value); setHeader(1); reconfigure();
          }}>{Object.entries(delimiters).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
          <label className="field"><span>Header row</span><input type="number" min="1" max={Math.max(1, rows.length - 1)}
            value={header} required onChange={(event) => { setHeader(event.target.value); reconfigure(); }} /></label>
          <label className="field"><span>First transaction row (optional)</span><input type="number" min={Number(header) + 1}
            max={last || rows.length} value={first} onChange={(event) => setFirst(event.target.value)} /></label>
          <label className="field"><span>Last transaction row (optional)</span><input type="number" min={first || Number(header) + 1}
            max={rows.length} value={last} onChange={(event) => setLast(event.target.value)} /></label>
          {dateOrder}
        </div>
        {!!headers.length && <>
          <label className="field"><span>How amounts are shown</span><select required value={mode} onChange={(event) => setSelectedMode(event.target.value)}>
            <option value="">Select an amount format</option><option value="split">Separate debit and credit columns</option>
            <option value="direction">Amount and a debit/credit column</option><option value="marker">Amount with a DR or CR suffix</option>
            <option value="negativeExpense">Negative amounts are expenses</option><option value="negativeIncome">Negative amounts are income</option>
          </select></label>
          <div className="form-grid">{keys.map((key) => <label className="field" key={key}><span>{columnLabels[key]}</span>
            <select required={key !== 'notes'} value={columns[key]} onChange={(event) => setMapping({ ...mapping, [key]: event.target.value })}>
              <option value="">Select a column</option>
              {headers.map((label, index) => <option key={index} value={index}>{index + 1}. {label || 'Unnamed column'}</option>)}
            </select></label>)}</div>
        </>}
      </>}
      {(error || parseError) && <p className="error-banner" role="alert">{error || parseError}</p>}
      <div className="dialog-actions">
        <button type="button" className="secondary-button" disabled={busy} onClick={discard}>Cancel</button>
        {text && !showSettings && <button className="secondary-button" type="button" disabled={busy} onClick={openSettings}>Import settings</button>}
        {text && <button className="primary-button" disabled={busy || !headers.length || !!parseError}>Preview transactions</button>}
      </div>
    </form>}
  </ConfirmationModal>;
}
