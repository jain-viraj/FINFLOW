import { lazy, Suspense, useRef } from 'react';
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { LoadingSpinner } from './components/LoadingSpinner';
import { useAuth } from './hooks/useAuth';
import { AuthLayout } from './layouts/AuthLayout';
import { DashboardLayout } from './layouts/DashboardLayout';
import { ForgotPassword, Login, Register, ResetPassword, VerifyOtp } from './pages/AuthPages';
import { Dashboard, Home } from './pages/DashboardPages';
import { Profile } from './pages/Profile';
import { Transactions } from './pages/Transactions';
import { Budgets } from './pages/Budgets';
import { Assistant } from './pages/Assistant';
import { Goals } from './pages/Goals';
import { Investments } from './pages/Investments';
const BillsEmis = lazy(() => import('./pages/BillsEmis').then(module => ({ default: module.BillsEmis })));
import { NotificationPanel } from './components/NotificationPanel';

function DashboardAssistant() {
  const { state } = useLocation();
  return state?.fromDashboard ? <Assistant /> : <Navigate to="/dashboard" replace />;
}

function ProtectedRoutes() {
  const { account, loading, connectionError, initialize } = useAuth();
  if (loading) return <main className="route-status"><LoadingSpinner label="Checking your session…" /></main>;
  if (connectionError) return <main className="route-status">
    <p role="alert">{connectionError}</p><button className="secondary-button" onClick={initialize}>Retry</button>
  </main>;
  return account ? <Outlet /> : <Navigate to="/login" replace />;
}

export default function App() {
  const recovery = useRef(null);

  return <Routes>
    <Route element={<AuthLayout />}>
      <Route path="/" element={<Home />} />
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route path="/forgot-password" element={<ForgotPassword recovery={recovery} />} />
      <Route path="/verify-otp" element={<VerifyOtp recovery={recovery} />} />
      <Route path="/reset-password" element={<ResetPassword recovery={recovery} />} />
    </Route>
    <Route element={<ProtectedRoutes />}>
      <Route element={<DashboardLayout />}>
        <Route path="/dashboard" element={<Dashboard />} />
        <Route path="/transactions" element={<Transactions />} />
        <Route path="/budgets" element={<Budgets />} />
        <Route path="/ai-assistant" element={<DashboardAssistant />} />
        <Route path="/goals" element={<Goals />} />
        <Route path="/investments" element={<Investments />} />
        <Route path="/bills-emis" element={<Suspense fallback={<LoadingSpinner label="Loading bills and EMIs..." />}><BillsEmis /></Suspense>} />
        <Route path="/notifications" element={<NotificationPanel />} />
        <Route path="/profile" element={<Profile />} />
      </Route>
    </Route>
    <Route path="*" element={<Navigate to="/" replace />} />
  </Routes>;
}
