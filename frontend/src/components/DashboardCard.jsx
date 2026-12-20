export function DashboardCard({ icon: Icon, title, value, helper, featured }) {
  return <section className={'metric-card ' + (featured ? 'metric-featured' : '')}>
    <span className="metric-icon"><Icon size={19} /></span>
    <h2>{title}</h2>
    <strong>{value}</strong>
    {helper && <p>{helper}</p>}
  </section>;
}
