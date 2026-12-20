import { lazy, Suspense, useState } from 'react';
import { ArrowDownLeft, ArrowRight, ArrowUpRight, ChevronDown, FileDown, ChartNoAxesCombined, Wallet } from 'lucide-react';
import { Link } from 'react-router-dom';
import { LoadingSpinner } from '../components/LoadingSpinner';

import { BudgetProgress } from '../components/BudgetProgress';
import { GoalProgress } from '../components/GoalProgress';
import { TransactionTable } from '../components/TransactionTable';
import { useApiQuery } from '../hooks/useApiQuery';
import { useAuth } from '../hooks/useAuth';
import { privateRequest } from '../services/api';
import { currency, shortDate } from '../utils/finance';

const DashboardCharts = lazy(() => import('../components/DashboardCharts'));
const periods = { DAY: 'Today', WEEK: 'This week', MONTH: 'This month', QUARTER: 'This quarter', YEAR: 'This year' };

function BalanceSummary({ data }) {
  const start = shortDate.format(new Date(data.start));
  const end = shortDate.format(new Date(data.end));
  return <>
    <div className="balance-summary">
      <section className="cash-panel">
        <h2><Wallet size={19} />Available balance</h2>
        <strong className="summary-number">{currency.format(data.availableBalance)}</strong>
        <dl>
          <div><dt><Link to="/goals">Goal savings <ArrowRight size={14} /></Link></dt>
            <dd>{currency.format(data.goalSavings)}</dd></div>
          <div><dt>Tracked net worth</dt><dd>{currency.format(data.totalWealth ?? data.balance)}</dd></div>
        </dl>
      </section>
      <section className="flow-panel">
        <h2>Net savings <span>{start === end ? start : start + ' – ' + end}</span></h2>
        <strong className={'summary-number ' + (data.savings < 0 ? 'deficit' : '')}>{currency.format(data.savings)}</strong>
        <dl>
          <div><dt><ArrowDownLeft size={17} />Income</dt><dd>{currency.format(data.income)}</dd></div>
          <div><dt><ArrowUpRight size={17} />Expenses</dt><dd>{currency.format(data.expenses)}</dd></div>
        </dl>
      </section>
    </div>
    <details className="balance-details">
      <summary>Portfolio &amp; savings rate <ChevronDown size={16} /></summary>
      <div>
        <Link to="/investments">Investment portfolio <ArrowRight size={14} /></Link>
        <strong>{data.portfolioValue == null ? 'Unavailable' : currency.format(data.portfolioValue)}</strong>
        {!!data.unpricedHoldings && <small>{data.unpricedHoldings} awaiting quotes</small>}
        <span>Monthly savings rate</span><strong>{data.monthlySavingsRate}%</strong>
      </div>
      <p>Tracked net worth includes cash and priced investments, less outstanding loan principal.</p>
    </details>
    <section className="data-panel dashboard-payments"><div className="panel-heading"><h2>Bills &amp; EMIs</h2><Link to="/bills-emis">View payments <ArrowRight size={16} /></Link></div>
      <div className="dashboard-payment-values"><div><small>Next 30 days</small><strong>{currency.format(data.upcomingPayments ?? 0)}</strong></div><div><small>EMI this month</small><strong>{currency.format(data.monthlyEmi ?? 0)}</strong></div><div><small>Loan liabilities</small><strong>{currency.format(data.loanLiabilities ?? 0)}</strong></div><div><small>EMI-to-income ratio</small><strong>{data.emiToIncomeRatio == null ? 'Unavailable' : `${data.emiToIncomeRatio}%`}</strong></div></div>
      {Number(data.emiToIncomeRatio) >= 40 && <p className="section-intro">EMIs account for at least 40% of monthly income. A commonly used budgeting guideline is around 40–50%, depending on circumstances.</p>}
      {!!data.upcomingOccurrences?.length && <p className="section-intro">Next tracked payment: {data.upcomingOccurrences[0].name} · {data.upcomingOccurrences[0].dueDate} · {currency.format(data.upcomingOccurrences[0].expectedPaise / 100)}</p>}
    </section>
  </>;
}

export function Dashboard() {
  const [period, setPeriod] = useState('MONTH');
  const [attempt, setAttempt] = useState(0);
  const summary = useApiQuery('/dashboard?period=' + period, attempt, true, true);
  const budgets = useApiQuery('/budgets', attempt);
  const goals = useApiQuery('/goals', attempt);
  const data = summary.data;
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState('');

  async function downloadReport() {
    setExporting(true);
    setExportError('');
    try {
      const [investmentResult, budgetResult, goalResult] = await Promise.allSettled([
        privateRequest({ url: '/investments/report', params: { start: data.start, end: data.end }, timeout: 90000 }),
        privateRequest({ url: '/budgets' }),
        privateRequest({ url: '/goals' }),
      ]);
      let investmentReport = investmentResult.status === 'fulfilled' ? investmentResult.value : null;
      if (!investmentReport) {
        try {
          const portfolio = await privateRequest({ url: '/investments' });
          investmentReport = { portfolio, comparableHoldings: 0,
            holdings: portfolio.holdings.map(holding => ({ holding, basis: 'Period valuation unavailable' })) };
        } catch { /* The PDF identifies unavailable investment data. */ }
      }
      const { createReport } = await import('../utils/financialReport');
      const bytes = await createReport(data, periods[period], investmentReport,
        budgetResult.status === 'fulfilled' ? budgetResult.value : null,
        goalResult.status === 'fulfilled' ? goalResult.value : null);
      const url = URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' }));
      const link = document.createElement('a');
      link.href = url;
      link.download = `FINFLOW-${period.toLowerCase()}-${data.start}-${data.end}.pdf`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    } catch {
      setExportError('Could not create the PDF. Please try again.');
    } finally {
      setExporting(false);
    }
  }
  return <main className="workspace finance-overview">
    <div className="page-heading">
      <h1>Financial overview</h1>
      <div className="page-actions">
        <label className="period-selector"><span className="sr-only">Dashboard period</span>
          <select value={period} disabled={exporting} onChange={(event) => setPeriod(event.target.value)}>
            {Object.entries(periods).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
          </select>
        </label>
        <button className="secondary-button" disabled={!data || exporting} onClick={downloadReport}>
          <FileDown size={18} />{exporting ? 'Creating PDF…' : 'Download PDF'}
        </button>
        <Link className="primary-button" to="/transactions">Transactions <ArrowRight size={16} /></Link>
      </div>
    </div>
    {exportError && <p role="alert" className="error-banner">{exportError}</p>}
    {summary.error ? <div className="account-card"><p role="alert">{summary.error}</p>
      <button className="secondary-button" onClick={() => setAttempt(attempt + 1)}>Retry</button></div> :
      summary.loading ? <div className="table-empty"><LoadingSpinner label="Loading overview…" /></div> :
        <>
          <BalanceSummary data={data} />
          <Suspense fallback={<div className="table-empty"><LoadingSpinner label="Loading charts…" /></div>}>
            <DashboardCharts data={data} period={period} />
          </Suspense>
          <section className="data-panel">
            <div className="panel-heading"><h2>Recent transactions</h2><Link to="/transactions">View all <ArrowRight size={16} /></Link></div>
            <TransactionTable items={data.recent} />
          </section>
          <section className="data-panel">
            <div className="panel-heading"><h2>Monthly budget utilization</h2>
              <Link to="/budgets">View budgets <ArrowRight size={16} /></Link></div>
            {budgets.loading ? <LoadingSpinner label="Loading budgets…" /> :
              budgets.error ? <p className="error-banner" role="alert">{budgets.error}</p> :
                !budgets.data.length ? <p className="table-empty">No budgets for this month.</p> :
                  <div className="budget-grid">{budgets.data.map((budget) => <div className="data-panel" key={budget.id}>
                    <h2>{budget.category.name}</h2><BudgetProgress budget={budget} />
                  </div>)}</div>}
          </section>
          <section className="data-panel">
            <div className="panel-heading"><h2>Savings goal progress</h2>
              <Link to="/goals">View goals <ArrowRight size={16} /></Link></div>
            {goals.loading ? <LoadingSpinner label="Loading goals…" /> :
              goals.error ? <p className="error-banner" role="alert">{goals.error}</p> :
                !goals.data.length ? <p className="table-empty">No savings goals yet.</p> :
                  <div className="budget-grid">{goals.data.slice(0, 4).map((goal) => <div className="data-panel" key={goal.id}>
                    <h2>{goal.name}</h2><GoalProgress goal={goal} />
                  </div>)}</div>}
          </section>
        </>}
  </main>;
}

export function Home() {
  const { account } = useAuth();
  return <div className="auth-form-wrap">
    <span className="overview-icon"><ChartNoAxesCombined size={27} /></span>
    <h1>Personal finance, in focus.</h1>
    <p className="section-intro">Create your FINFLOW workspace to manage your finances in one place.</p>
    <div className="home-actions">
      <Link className="primary-button" to={account ? '/dashboard' : '/register'}>
        {account ? 'Open dashboard' : 'Create account'}<ArrowRight size={18} />
      </Link>
      {!account && <Link className="secondary-button" to="/login">Sign in</Link>}
    </div>
  </div>;
}
