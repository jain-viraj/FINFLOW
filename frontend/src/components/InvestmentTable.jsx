import { ArrowDown, ArrowUp, ArrowUpDown } from 'lucide-react';
import { assetTypes, holdingMoney } from '../utils/investments';
import { currency } from '../utils/finance';
import { HoldingActions, HoldingDayChange, HoldingPrice, HoldingValuation } from './InvestmentCard';
import { GainValue } from './InvestmentGain';

const columns = [
  ['name','Name / symbol'], ['type','Asset type'], ['quantity','Units'], ['averageBuyPrice','Avg buy price'],
  ['unitPrice','Current price'], ['dayChange','Day change'], ['dayChangePercentage','Day %'],
  ['investedAmount','Invested'], ['marketValue','Current value'], ['profitLoss','P/L'],
  ['returnPercentage','Return %'], ['portfolioShare','Portfolio %'],
];
const units = new Intl.NumberFormat('en-IN',{maximumFractionDigits:6});

export function InvestmentTable({ holdings, sort, onSort, onEdit, onDelete }) {
  return <div className="investment-table-scroll" tabIndex={0} role="region" aria-label="Scrollable investment holdings table">
    <table className="investment-table"><caption className="sr-only">Investment holdings and valuations</caption>
      <thead><tr>{columns.map(([key,label]) => {
        const active=sort.key===key;
        const Icon=active?(sort.direction==='asc'?ArrowUp:ArrowDown):ArrowUpDown;
        return <th key={key} scope="col" aria-sort={active?(sort.direction==='asc'?'ascending':'descending'):'none'}><button type="button" onClick={()=>onSort(key)}>{label}<Icon size={14} aria-hidden="true" /></button></th>;
      })}<th scope="col">Actions</th></tr></thead>
      <tbody>{holdings.map(row=><tr key={row.id}>
        <th scope="row"><span className="investment-table-name">{row.name}</span>{row.symbol && <small>{row.symbol}</small>}<HoldingValuation holding={row}/></th>
        <td>{assetTypes[row.type]}</td><td>{units.format(row.quantity)}</td><td><HoldingPrice value={row.averageBuyPrice}/></td><td><HoldingPrice value={row.unitPrice}/></td>
        <td><HoldingDayChange holding={row} amountOnly/></td><td><HoldingDayChange holding={row} percentOnly/></td>
        <td>{currency.format(holdingMoney(row,'investedAmount'))}</td><td><HoldingPrice value={holdingMoney(row,'marketValue')}/></td>
        <td><GainValue value={holdingMoney(row,'profitLoss')} label="Profit or loss"/></td><td><GainValue value={row.returnPercentage} percent label="Return"/></td>
        <td>{row.portfolioShare==null?'—':`${Number(row.portfolioShare).toFixed(2)}%`}</td><td><HoldingActions holding={row} onEdit={onEdit} onDelete={onDelete}/></td>
      </tr>)}</tbody>
    </table>
  </div>;
}
