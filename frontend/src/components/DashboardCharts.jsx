import { Bar, BarChart, CartesianGrid, Cell, Line, LineChart, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { currency, shortDate, shortMonth } from '../utils/finance';

const colors = ['#146344', '#4f9275', '#8eba7c', '#576d83', '#a8915b', '#9c728a', '#6f8074'];
const incomeColor = '#228158';
const expenseColor = '#818d9d';
const axisMoney = (value) => new Intl.NumberFormat('en-IN', { notation: 'compact' }).format(value);
const money = (value) => currency.format(value);

function labelForRange(start, end) {
  const startLabel = shortDate.format(new Date(start));
  return start === end ? startLabel : startLabel + ' – ' + shortDate.format(new Date(end));
}

function NoData() {
  return <div className="chart-empty">No activity in this period.</div>;
}

export default function DashboardCharts({ data, period }) {
  const categories = data.expenseCategories
    .map((row) => row.category === 'Other' ? { ...row, category: 'Miscellaneous' } : row);
  const label = (date) => (['QUARTER', 'YEAR'].includes(period) ? shortMonth : shortDate).format(new Date(date));
  const hasFlow = data.cashFlow.some((row) => Number(row.income) || Number(row.expenses));
  const hasTrend = data.monthlySpending.some((row) => Number(row.expenses));
  return <div className="analytics-grid">
    <section className="data-panel chart-panel">
      <h2>Income vs. expenses</h2>
      {hasFlow ? <>
        <div className="chart-legend"><span><i style={{ background: incomeColor }} />Income</span>
          <span><i style={{ background: expenseColor }} />Expenses</span></div>
        <div className="chart-frame" aria-label="Income and expenses bar chart">
          <ResponsiveContainer width="100%" height="100%">
            <BarChart data={data.cashFlow} margin={{ left: 4, right: 10, top: 12 }}>
              <CartesianGrid vertical={false} stroke="#e5ece7" />
              <XAxis dataKey="start" tickFormatter={label} tickLine={false} axisLine={false} tick={{ fill: '#52665b', fontSize: 12 }} />
              <YAxis tickFormatter={axisMoney} tickLine={false} axisLine={false} width={48} tick={{ fill: '#52665b', fontSize: 12 }} />
              <Tooltip formatter={money} labelFormatter={label} />
              <Bar dataKey="income" name="Income" fill={incomeColor} radius={[4, 4, 0, 0]} maxBarSize={36} />
              <Bar dataKey="expenses" name="Expenses" fill={expenseColor} radius={[4, 4, 0, 0]} maxBarSize={36} />
            </BarChart>
          </ResponsiveContainer>
        </div>
      </> : <NoData />}
    </section>
    <section className="data-panel chart-panel">
      <h2>Expenses by category</h2>
      <p className="section-intro">{labelForRange(data.start, data.end)}</p>
      {categories.length ? <div className="expense-split">
        <div className="donut-chart">
          <ResponsiveContainer width="100%" height="100%">
            <PieChart><Pie data={categories} dataKey="amount" nameKey="category" innerRadius="56%" outerRadius="85%">
              {categories.map((row, index) => <Cell key={row.category} fill={colors[index % colors.length]} />)}
            </Pie><Tooltip formatter={money} /></PieChart>
          </ResponsiveContainer>
        </div>
        <ul className="category-legend">
          {categories.map((row, index) => <li key={row.category}>
            <span><i style={{ background: colors[index % colors.length] }} />{row.category}</span>
            <strong>{money(row.amount)}</strong>
          </li>)}
        </ul>
      </div> : <NoData />}
    </section>
    <section className="data-panel chart-panel trend-panel">
      <h2>Monthly spending</h2>
      <p className="section-intro">Last six months</p>
      {hasTrend ? <div className="chart-frame" aria-label="Six month spending trend">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={data.monthlySpending} margin={{ left: 4, right: 16, top: 15 }}>
            <CartesianGrid vertical={false} stroke="#e5ece7" />
            <XAxis dataKey="start" tickFormatter={(date) => shortMonth.format(new Date(date))} tickLine={false} axisLine={false} />
            <YAxis tickFormatter={axisMoney} tickLine={false} axisLine={false} width={48} />
            <Tooltip formatter={money} labelFormatter={(date) => shortMonth.format(new Date(date))} />
            <Line dataKey="expenses" name="Expenses" type="monotone" stroke={incomeColor} strokeWidth={3} />
          </LineChart>
        </ResponsiveContainer>
      </div> : <NoData />}
    </section>
  </div>;
}
