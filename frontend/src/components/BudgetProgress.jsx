import { currency } from '../utils/finance';

export function BudgetProgress({ budget }) {
  const over = budget.utilization >= 100;
  const nearing = budget.utilization >= 80;
  return <div className="budget-progress">
    <progress max={100} value={Math.min(100, budget.utilization)} aria-label={budget.category.name + ' budget utilization'}
      className={over ? 'progress-over' : nearing ? 'progress-near' : ''} />
    <div className="budget-figures">
      <span>{currency.format(budget.spent)} spent · {budget.utilization}%</span>
      <span>{currency.format(Math.abs(budget.remaining))} {budget.remaining < 0 ? 'over' : 'left'}</span>
    </div>
  </div>;
}
