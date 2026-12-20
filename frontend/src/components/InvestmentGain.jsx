import { ArrowDownRight, ArrowUpRight } from 'lucide-react';
import { currency } from '../utils/finance';

export function GainValue({ value, percent = false, label = 'Change', missing = 'Unavailable', title }) {
  if (value == null || !Number.isFinite(Number(value))) return <span className="investment-unavailable" title={title}><span className="sr-only">{label}: {title ?? 'Unavailable'}</span><span aria-hidden="true">{missing}</span></span>;
  const numeric = Number(value);
  const positive = numeric > 0, negative = numeric < 0;
  const absolute = String(value).replace(/^-/, '');
  const formatted = percent ? `${new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(absolute)}%` : currency.format(absolute);
  const direction = positive ? 'Gain' : negative ? 'Loss' : 'No change';
  return <span className={`investment-gain ${positive ? 'gain-positive' : negative ? 'gain-negative' : 'gain-neutral'}`} title={title}>
    <span className="sr-only">{label}: {direction}{numeric !== 0 ? ` of ${formatted}` : ' (zero)'}</span>
    <span className="gain-visual" aria-hidden="true">{positive ? <ArrowUpRight size={16} /> : negative ? <ArrowDownRight size={16} /> : null}{positive ? '+' : negative ? '-' : ''}{formatted}</span>
  </span>;
}
