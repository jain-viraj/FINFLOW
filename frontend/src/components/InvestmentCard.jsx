import { Pencil, Trash2, Clock } from 'lucide-react';
import { currency } from '../utils/finance';
import { assetTypes, investmentDate, holdingMoney } from '../utils/investments';
import { GainValue } from './InvestmentGain';

const tradeTime = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Kolkata' });
export const dayTooltip = 'Not available from this price source';
export const quoteSource = { TEJHQ: 'TejHQ', TWELVE_DATA: 'Twelve Data', UPSTOX: 'Upstox', MANUAL: 'Manual' };

export function HoldingPrice({ value }) {
  return value == null ? <span className="investment-unavailable">Price unavailable</span> : currency.format(value);
}

export function HoldingDayChange({ holding, percentOnly = false, amountOnly = false }) {
  const title = holding.stalePrice && holding.instrumentKey ? 'Day change unavailable because the price is stale' : dayTooltip;
  return <span className="holding-day-change">
    {!percentOnly && <GainValue value={holdingMoney(holding, 'dayChange')} label="Day change" missing="—" title={holding.dayChange == null ? title : undefined} />}
    {!amountOnly && <GainValue value={holding.dayChangePercentage} percent label="Day change percentage" missing="—" title={holding.dayChangePercentage == null ? title : undefined} />}
  </span>;
}

export function HoldingActions({ holding, onEdit, onDelete }) {
  return <div className="row-actions investment-actions">
    <button type="button" onClick={() => onEdit(holding)} aria-label={'Edit ' + holding.name} title={'Edit ' + holding.name}><Pencil size={17} /></button>
    <button type="button" onClick={() => onDelete(holding)} aria-label={'Delete ' + holding.name} title={'Delete ' + holding.name}><Trash2 size={17} /></button>
  </div>;
}

export function HoldingValuation({ holding }) {
  const source = quoteSource[holding.valuationSource] ?? 'Market data';
  const kind = { LIVE:'Live trade', RECENT:'Recent trade', LAST_KNOWN:'Last known trade', DAILY_CLOSE:'Daily close', MANUAL:'Manual valuation' }[holding.quoteStatus] ?? 'Valuation';
  return <p className="holding-valuation">
    {holding.valuationAt ? <>{source !== 'Manual' && `${source} · `}{kind} · {tradeTime.format(new Date(holding.valuationAt))} IST</> : <>Price unavailable{holding.instrumentKey && ` · ${holding.instrumentKey}`}</>}
    {holding.stalePrice && <span className="investment-stale"><Clock size={13} /> Stale price</span>}
  </p>;
}

export function InvestmentCard({ holding, onEdit, onDelete }) {
  return <article className="data-panel investment-card">
    <div className="panel-heading">
      <div className="holding-title"><h2>{holding.name}</h2><p>{[holding.symbol, assetTypes[holding.type], holding.sector].filter(Boolean).join(' · ')}</p></div>
      <HoldingActions holding={holding} onEdit={onEdit} onDelete={onDelete} />
    </div>
    <dl className="holding-metrics">
      <div><dt>Invested</dt><dd>{currency.format(holdingMoney(holding,'investedAmount'))}</dd></div>
      <div><dt>Current value</dt><dd><HoldingPrice value={holdingMoney(holding,'marketValue')} /></dd></div>
      <div><dt>Profit / loss</dt><dd><GainValue value={holdingMoney(holding,'profitLoss')} label="Profit or loss" /></dd></div>
      <div><dt>Return</dt><dd><GainValue value={holding.returnPercentage} percent label="Return" /></dd></div>
      <div><dt>Units</dt><dd>{new Intl.NumberFormat('en-IN',{maximumFractionDigits:6}).format(holding.quantity)}</dd></div>
      <div><dt>Average buy price</dt><dd><HoldingPrice value={holding.averageBuyPrice} /></dd></div>
      <div><dt>Current unit price</dt><dd><HoldingPrice value={holding.unitPrice} /></dd></div>
      <div><dt>Day change</dt><dd><HoldingDayChange holding={holding} /></dd></div>
      <div><dt>Portfolio share</dt><dd>{holding.portfolioShare == null ? '—' : `${Number(holding.portfolioShare).toFixed(2)}%`}</dd></div>
      <div><dt>Purchased</dt><dd>{investmentDate.format(new Date(holding.purchaseDate))}</dd></div>
    </dl>
    {holding.notes && <p className="holding-notes">{holding.notes}</p>}
    <HoldingValuation holding={holding}/>
  </article>;
}
