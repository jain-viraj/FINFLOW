import { todayInIndia } from './finance.js';

export function parseStatement(text, separator, maxRows = Infinity) {
  const rows = [];
  let row = [], field = '', quoted = false, closed = false;
  text = text.replace(/^\uFEFF/, '');
  for (let index = 0; index < text.length; index++) {
    const char = text[index];
    if (quoted) {
      if (char === '"' && text[index + 1] === '"') {
        field += '"';
        index++;
      } else if (char === '"') {
        quoted = false;
        closed = true;
      } else {
        field += char;
      }
    } else if (char === separator || char === '\r' || char === '\n') {
      row.push(field.trim());
      field = '';
      closed = false;
      if (char === separator) continue;
      if (char === '\r' && text[index + 1] === '\n') index++;
      rows.push(row);
      if (rows.length >= maxRows) return rows;
      row = [];
    } else if (char === '"' && !field && !closed) {
      quoted = true;
    } else if (char === '"' || (closed && !/\s/.test(char))) {
      throw new Error('A field has invalid CSV quoting.');
    } else if (!closed) {
      field += char;
    }
  }
  if (quoted) throw new Error('A quoted field is missing its closing quote.');
  if (row.length || field || closed) rows.push([...row, field.trim()]);
  return rows;
}

const aliases = {
  date: /^(date|txn date|tran date|trans date|transaction date|posting date|booking date|value date)$/,
  description: /^(description|transaction description|narration|particulars|details|transaction details|remarks|transaction remarks|txn remarks)$/,
  debit: /^(debit|debits|debit amount|withdrawal|withdrawals|withdrawal amt|withdrawal amount|paid out|money out|dr amount)$/,
  credit: /^(credit|credits|credit amount|deposit|deposits|deposit amt|deposit amount|paid in|money in|cr amount)$/,
  amount: /^(amount|transaction amount|txn amount)$/,
  direction: /^(type|transaction type|debit credit|credit debit|dr cr|cr dr|d c|c d)$/,
  notes: /^(reference|reference number|ref no|cheque number|notes)$/,
};

export function suggestColumns(header) {
  const normalized = header.map((value) => value.toLowerCase().replace(/\b(inr|rs)\b/g, '')
    .replace(/[^a-z0-9]+/g, ' ').trim());
  return Object.fromEntries(Object.entries(aliases).map(([key, pattern]) => {
    const matches = normalized.map((value, index) => pattern.test(value) ? index : -1).filter((index) => index >= 0);
    if (key === 'date' && matches.length > 1) {
      const transactionDates = matches.filter((index) => /^(txn|tran|trans|transaction) date$/.test(normalized[index]));
      if (transactionDates.length === 1) return [key, String(transactionDates[0])];
    }
    return [key, matches.length === 1 ? String(matches[0]) : ''];
  }));
}

function dateValue(value, order, today) {
  const parts = value.match(/^(\d{1,4})[-/. ](\d{1,2}|[a-z]{3})[-/. ](\d{1,4})$/i);
  if (!parts) throw new Error('Date format is unsupported.');
  let [, a, b, c] = parts;
  const yearFirst = a.length === 4;
  if (order === 'YMD' && !yearFirst) throw new Error('Expected a date with the year first.');
  let [year, month, day] = yearFirst ? [a, b, c] : order === 'MDY' ? [c, a, b] : [c, b, a];
  if (!yearFirst && /^[a-z]+$/i.test(b)) [month, day] = [b, a];
  if (year.length === 2) year = '20' + year;
  if (/^[a-z]+$/i.test(month)) {
    month = String(['jan','feb','mar','apr','may','jun','jul','aug','sep','oct','nov','dec'].indexOf(month.toLowerCase()) + 1);
  }
  const iso = [year, month.padStart(2, '0'), day.padStart(2, '0')].join('-');
  const parsed = new Date(iso + 'T00:00:00Z');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(iso) || Number.isNaN(parsed.valueOf()) ||
      parsed.toISOString().slice(0, 10) !== iso || year < '1900' || iso > today) {
    throw new Error('Date is invalid or in the future.');
  }
  return iso;
}

function money(value) {
  let raw = value.trim().replace(/^(?:INR\s*|Rs\.?\s*|\u20b9\s*)/i, '').replace(/\s*INR$/i, '');
  if (raw === '' || raw === '-' || raw === '—') return { amount: '0.00', negative: false, marker: '' };
  const marker = raw.match(/\s*(CR|DR)$/i)?.[1].toUpperCase() ?? '';
  raw = raw.replace(/\s*(CR|DR)$/i, '');
  const negative = raw.startsWith('-') || /^\(.*\)$/.test(raw);
  raw = raw.replace(/^[-+]/, '').replace(/^\((.*)\)$/, '$1');
  if (!/^(?:\d+|\d{1,3}(?:,\d{3})+|\d{1,2}(?:,\d{2})+,\d{3})(?:\.\d{1,2})?$/.test(raw)) {
    throw new Error('Amount must be an INR value with up to two decimal places.');
  }
  const [whole, fraction = ''] = raw.replaceAll(',', '').split('.');
  const digits = whole.replace(/^0+(?=\d)/, '');
  if (digits.length > 17) throw new Error('Amount exceeds the transaction limit.');
  return { amount: digits + '.' + fraction.padEnd(2, '0'), negative, marker };
}

function transactionAmount(read, mode) {
  if (mode === 'split') {
    const debit = money(read('debit'));
    const credit = money(read('credit'));
    if (debit.negative || credit.negative || debit.marker === 'CR' || credit.marker === 'DR') {
      throw new Error('Debit or credit conflicts with the amount sign or marker.');
    }
    const hasDebit = debit.amount !== '0.00';
    const hasCredit = credit.amount !== '0.00';
    if (hasDebit === hasCredit) throw new Error('Expected a positive value in exactly one of debit or credit.');
    return { amount: hasDebit ? debit.amount : credit.amount, type: hasDebit ? 'EXPENSE' : 'INCOME' };
  }

  const { amount, negative, marker } = money(read('amount'));
  if (amount === '0.00') throw new Error('Amount must be greater than zero.');
  const direction = mode === 'direction' ? read('direction').toUpperCase() :
    mode === 'marker' ? marker : (negative === (mode === 'negativeExpense') ? 'DR' : 'CR');
  const type = /^(C|CR|CREDIT|DEPOSIT|INCOME|INFLOW)$/.test(direction) ? 'INCOME' :
    /^(D|DR|DEBIT|WITHDRAWAL|EXPENSE|OUTFLOW)$/.test(direction) ? 'EXPENSE' : '';
  if (!type || (marker && (marker === 'CR') !== (type === 'INCOME'))) {
    throw new Error('Transaction direction is missing or conflicts with the amount.');
  }
  return { amount, type };
}

export function suggestStatementDateOrder(source, dateColumn) {
  const orders = new Set();
  let ambiguous = false;
  for (const { cells } of source) {
    const date = cells[dateColumn] ?? '';
    if (/^\d{4}[-/. ]|[-/. ][a-z]{3}[-/. ]/i.test(date)) continue;
    const match = /^(\d{1,2})[-/. ](\d{1,2})[-/. ]\d{2,4}$/.exec(date);
    if (!match) continue;
    const first = Number(match[1]), second = Number(match[2]);
    if (first > 12 && second <= 12) orders.add('DMY');
    else if (second > 12 && first <= 12) orders.add('MDY');
    else if (first !== second && first <= 12 && second <= 12) ambiguous = true;
  }
  if (orders.size > 1 || (!orders.size && ambiguous)) return '';
  return orders.values().next().value ?? 'DMY';
}

export function suggestStatementAmountMode(columns, source) {
  if (columns.debit && columns.credit) return 'split';
  if (columns.amount && columns.direction) return 'direction';
  if (columns.amount && source.length && source.every(({ cells }) => /(?:CR|DR)\s*$/i.test(cells[columns.amount] ?? ''))) {
    return 'marker';
  }
  return '';
}

export function normalizeStatement(source, columns, mode, order, width) {
  const today = todayInIndia();
  return source.map(({ cells, number }) => {
    const read = (key) => cells[columns[key]] ?? '';
    try {
      if (cells.length !== width) throw new Error('Column count differs from the header.');
      const description = read('description');
      const notes = read('notes');
      if (!description || description.length > 200) throw new Error('Description must have 1 to 200 characters.');
      if (notes.length > 1000) throw new Error('Notes exceed 1,000 characters.');
      const { amount, type } = transactionAmount(read, mode);
      return { number, input: { amount, type, description, notes,
        transactionDate: dateValue(read('date'), order, today), category: 'OTHER', paymentMethod: 'OTHER' } };
    } catch (error) {
      return { number, error: error.message };
    }
  });
}
