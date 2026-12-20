import { ArrowUpRight, ChartNoAxesCombined } from 'lucide-react';
import { Link, Outlet, useLocation } from 'react-router-dom';
import { Brand } from '../components/Brand';

export function AuthLayout() {
  const isHome = useLocation().pathname === "/";
  return <main className={isHome ? "auth-shell auth-home" : "auth-shell"}>
    <aside className="auth-aside">
      <Link to="/" aria-label="FINFLOW home"><Brand /></Link>
      <div className="auth-message">
        {!isHome && <span className="auth-glyph"><ChartNoAxesCombined size={31} /></span>}
        <h2>See where your<br className="home-heading-break" /> money goes.</h2>
        <p>Understand your spending and build better habits with one place for your finances.</p>
      </div>
    </aside>
    <section className="auth-content">
      <Link className="mobile-brand" to="/"><Brand /></Link>
      {!isHome && <Link className="home-link" to="/">Home <ArrowUpRight size={15} /></Link>}
      <Outlet />
    </section>
  </main>;
}
