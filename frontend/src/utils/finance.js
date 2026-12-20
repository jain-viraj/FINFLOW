export const currency = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });
export const CURRENCY_SYMBOL = '\u20B9';
export const fullDate = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
export const shortDate = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', timeZone: 'UTC' });
export const shortMonth = new Intl.DateTimeFormat('en-IN', { month: 'short', timeZone: 'UTC' });

export const paymentMethods = {
  CASH: 'Cash', CARD: 'Card', UPI: 'UPI', BANK_TRANSFER: 'Bank transfer', OTHER: 'Other',
};

export function todayInIndia() {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit', day: '2-digit',
  }).formatToParts(new Date());
  const date = Object.fromEntries(parts.map(({ type, value }) => [type, value]));
  return [date.year, date.month, date.day].join('-');
}

export function formatDate(value) {
  if (!value) return '—';
  const date = new Date(`${String(value).slice(0,10)}T00:00:00Z`);
  return Number.isNaN(date.getTime()) ? '—' : fullDate.format(date);
}

export function formatPaise(value) {
  if (value == null) return '—';
  const amount = BigInt(value);
  const absolute = amount < 0n ? -amount : amount;
  const decimal = `${amount < 0n ? '-' : ''}${absolute / 100n}.${String(absolute % 100n).padStart(2, '0')}`;
  return currency.format(decimal);
}
