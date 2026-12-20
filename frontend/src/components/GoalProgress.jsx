import { currency } from '../utils/finance';

export function GoalProgress({ goal }) {
  return <div className="budget-progress">
    <progress max={100} value={Math.min(100, goal.progress)} aria-label={goal.name + ' progress'} />
    <div className="budget-figures">
      <span>{currency.format(goal.saved)} saved · {goal.progress}%</span>
      <span>{currency.format(goal.remaining)} remaining</span>
    </div>
  </div>;
}
