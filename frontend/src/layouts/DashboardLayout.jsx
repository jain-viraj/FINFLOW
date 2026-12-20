import { useState } from 'react';
import { Sparkles, ArrowLeftRight, Bell, BriefcaseBusiness, ChartPie, CalendarClock, LayoutDashboard, LogOut, Menu, Target, UserRound, X } from 'lucide-react';
import { NavLink, Outlet, useLocation } from 'react-router-dom';
import { Brand } from '../components/Brand';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useAuth } from '../hooks/useAuth';
import { errorMessage } from '../services/api';

export function DashboardLayout() {
  const auth = useAuth();
  const { pathname } = useLocation();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function signOut() {
    setBusy(true);
    setError('');
    try {
      await auth.signOut();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  return <div className="dashboard-shell">
    {mobileOpen && <button className="sidebar-scrim" onClick={() => setMobileOpen(false)} aria-label="Close navigation" />}
    <aside id="dashboard-navigation" className={'sidebar ' + (mobileOpen ? 'sidebar-open' : '')}>
      <div className="sidebar-brand"><Brand />
        <button className="mobile-toggle" onClick={() => setMobileOpen(false)} aria-label="Close navigation"><X size={23} /></button>
      </div>
      <nav aria-label="Main menu">
        <NavLink to="/dashboard" onClick={() => setMobileOpen(false)}><LayoutDashboard size={19} />Overview</NavLink>
        <NavLink to="/transactions" onClick={() => setMobileOpen(false)}><ArrowLeftRight size={19} />Transactions</NavLink>
        <NavLink to="/budgets" onClick={() => setMobileOpen(false)}><ChartPie size={19} />Budgets</NavLink>
        <NavLink to="/goals" onClick={() => setMobileOpen(false)}><Target size={19} />Goals</NavLink>
        <NavLink to="/investments" onClick={() => setMobileOpen(false)}><BriefcaseBusiness size={19} />Investments</NavLink>
        <NavLink to="/bills-emis" onClick={() => setMobileOpen(false)}><CalendarClock size={19} />Bills &amp; EMIs</NavLink>
        <NavLink to="/notifications" onClick={() => setMobileOpen(false)}><Bell size={19} />Notifications</NavLink>
        <NavLink to="/profile" onClick={() => setMobileOpen(false)}><UserRound size={19} />Profile</NavLink>
      </nav>
      <div className="sidebar-footer">
        <button className="sign-out" disabled={busy} onClick={signOut}>
          {busy ? <LoadingSpinner label="Signing out…" /> : <><LogOut size={18} />Sign out</>}
        </button>
        {error && <p className="error-banner" role="alert">{error}</p>}
      </div>
    </aside>
    <div className="dashboard-main">
      <header className="topbar">
        <div className="topbar-label">
          <button className="mobile-toggle" aria-controls="dashboard-navigation" aria-expanded={mobileOpen}
            onClick={() => setMobileOpen(!mobileOpen)} aria-label="Open navigation"><Menu size={22} /></button>
          Personal workspace
        </div>
        <NavLink className="account-pill" to="/profile">
          <span className="avatar">{auth.account.fullName.slice(0, 1).toUpperCase()}</span>
          <span>{auth.account.fullName}</span>
        </NavLink>
      </header>
      <Outlet />
      {pathname === '/dashboard' && <NavLink className="assistant-launch" to="/ai-assistant" state={{ fromDashboard: true }} aria-label="Ask FINFLOW AI">
        <Sparkles size={22} />
      </NavLink>}
    </div>
  </div>;
}
