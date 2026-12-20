import { ArrowUpRight, ChartNoAxesCombined, LockKeyhole } from 'lucide-react';
import { Link, Outlet } from 'react-router-dom';
import { Brand } from '../components/Brand';

export function AuthLayout() {
  return <main className="auth-shell">
    <aside className="auth-aside">
      <Link to="/" aria-label="FINFLOW home"><Brand /></Link>
      <div className="auth-message">
        <span className="auth-glyph"><ChartNoAxesCombined size={31} /></span>
        <h2>See where your<br />money goes.</h2>
        <p>Understand your spending and build better habits with one place for your finances.</p>
      </div>
      <span className="privacy"><LockKeyhole size={15} /> Private by design</span>
    </aside>
    <section className="auth-content">
      <Link className="mobile-brand" to="/"><Brand /></Link>
      <Link className="home-link" to="/">Home <ArrowUpRight size={15} /></Link>
      <Outlet />
    </section>
  </main>;
}
