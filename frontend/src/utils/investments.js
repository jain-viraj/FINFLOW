export const assetTypes = {
  STOCKS: 'Stocks', MUTUAL_FUNDS: 'Mutual funds', SIP: 'SIPs', GOLD: 'Gold',
  FIXED_DEPOSIT: 'Fixed deposits', REAL_ESTATE: 'Real estate', OTHER: 'Other assets',
};

export const investmentDate = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Asia/Kolkata',
});

export function returnLabel(value) {
  return value == null ? 'Unavailable' : value + '%';
}

// Keep monetary subtotals in integer paise, including negative profits.
export function toPaise(value) {
  if (value == null) return null;
  const match = String(value).match(/^(-?)(\d+)(?:\.(\d+))?$/);
  if (!match) return null;
  const digits = (match[3] ?? '').padEnd(3, '0');
  const amount = BigInt(match[2]) * 100n + BigInt(digits.slice(0, 2)) + (Number(digits[2]) >= 5 ? 1n : 0n);
  return match[1] ? -amount : amount;
}

export function fromPaise(value) {
  if (value == null) return null;
  const negative = value < 0n;
  const absolute = negative ? -value : value;
  return `${negative ? '-' : ''}${absolute / 100n}.${String(absolute % 100n).padStart(2, '0')}`;
}

export function percentage(part, base) {
  if (part == null || base == null || base === 0n) return null;
  const negative = (part < 0n) !== (base < 0n);
  const numerator = (part < 0n ? -part : part) * 10000n;
  const denominator = base < 0n ? -base : base;
  const rounded = (numerator * 2n + denominator) / (denominator * 2n);
  return fromPaise(negative ? -rounded : rounded);
}

export function holdingMoney(row, field) {
  const exactKey = { investedAmount: 'investedExact', marketValue: 'valueExact', profitLoss: 'profitExact', dayChange: 'dayChangeExact', previousCloseValue: 'previousCloseExact' }[field];
  return (exactKey && row[exactKey] != null) ? row[exactKey] : row[field];
}

export function summarizeHoldings(rows) {
  let invested = 0n, value = 0n, day = 0n, dayBase = 0n, unpriced = 0, covered = 0;
  for (const row of rows) {
    invested += toPaise(holdingMoney(row, 'investedAmount')) ?? 0n;
    const current = toPaise(holdingMoney(row, 'marketValue'));
    if (current == null) unpriced++; else value += current;
    const change = toPaise(holdingMoney(row, 'dayChange'));
    const previous = toPaise(holdingMoney(row, 'previousCloseValue'));
    if (change != null && previous != null) { day += change; dayBase += previous; covered++; }
  }
  const profit = unpriced === 0 ? value - invested : null;
  return { investedAmount: fromPaise(invested), marketValue: rows.length > 0 && unpriced === rows.length ? null : fromPaise(value),
    profitLoss: fromPaise(profit), returnPercentage: percentage(profit, invested), unpricedHoldings: unpriced,
    dayChange: covered ? fromPaise(day) : null, dayChangePercentage: covered ? percentage(day, dayBase) : null, dayChangeHoldings: covered };
}

const collator = new Intl.Collator('en-IN', { sensitivity: 'base', numeric: true });
function compareDecimal(a, b) {
  const parse = value => {
    const match = String(value).match(/^(-?)(\d+)(?:\.(\d+))?$/);
    if (!match) return null;
    const fraction = (match[3] ?? '').padEnd(12, '0').slice(0, 12);
    return BigInt(`${match[1]}${match[2]}${fraction}`);
  };
  const left = parse(a), right = parse(b);
  if (left == null || right == null) return Number(a) - Number(b);
  return left === right ? 0 : left < right ? -1 : 1;
}

export function visibleHoldings(holdings, search, type, sort) {
  const term = search.trim().toLocaleLowerCase('en-IN');
  const filtered = holdings.filter(row => (!type || row.type === type) &&
    (!term || [row.name, row.symbol, row.instrumentKey].some(value => value?.toLocaleLowerCase('en-IN').includes(term))));
  if (!sort?.key) return filtered;
  return filtered.sort((a, b) => {
    const left = holdingMoney(a, sort.key), right = holdingMoney(b, sort.key);
    if (left == null || right == null) return left == null ? (right == null ? collator.compare(a.name,b.name) : 1) : -1;
    const result = ['name', 'type'].includes(sort.key) ? collator.compare(String(left), String(right)) : compareDecimal(left, right);
    return (sort.direction === 'desc' ? -result : result) || collator.compare(a.name, b.name) || (a.id - b.id);
  });
}

export function allocationSlices(holdings, grouping) {
  const groups = new Map();
  let total = 0n;
  for (const row of holdings) {
    const value = toPaise(holdingMoney(row, 'marketValue'));
    if (value == null || value <= 0n) continue;
    const key = grouping === 'holding' ? String(row.id) : grouping === 'sector' ? (row.sector?.trim().toLowerCase() || 'unclassified') : row.type;
    const label = grouping === 'holding' ? row.name : grouping === 'sector' ? (row.sector?.trim() || 'Unclassified') : (assetTypes[row.type] ?? row.type);
    const existing = groups.get(key);
    groups.set(key, { key, label: existing?.label ?? label, amount: (existing?.amount ?? 0n) + value });
    total += value;
  }
  const sorted = [...groups.values()].sort((a,b) => a.amount === b.amount ? collator.compare(a.label,b.label) : a.amount > b.amount ? -1 : 1);
  const slices = sorted.filter(row => row.amount * 100n >= total * 2n);
  const small = sorted.filter(row => row.amount * 100n < total * 2n);
  if (small.length) slices.push({ key: '__grouped_other__', label: 'Other', amount: small.reduce((sum,row) => sum + row.amount,0n), members: small });
  return slices.sort((a,b) => a.amount === b.amount ? collator.compare(a.label,b.label) : a.amount > b.amount ? -1 : 1).map(row => ({
    key: row.key, label: row.label, value: fromPaise(row.amount), percentage: percentage(row.amount,total), chartValue: Number(row.amount) / 100,
    members: row.members?.map(item=>({label:item.label,value:fromPaise(item.amount),percentage:percentage(item.amount,total)})),
  }));
}

export function viewPreference(accountId, storage) {
  try { const value=(storage ?? globalThis.localStorage)?.getItem(`finflow-investment-view:${accountId}`); return value==='cards'||value==='table'?value:null; }
  catch { return null; }
}

export function saveViewPreference(accountId, view, storage) {
  try { (storage ?? globalThis.localStorage)?.setItem(`finflow-investment-view:${accountId}`,view); } catch { /* The current session still retains its choice. */ }
}
