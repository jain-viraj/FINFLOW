import { LoaderCircle } from 'lucide-react';

export function LoadingSpinner({ label = 'Loading…' }) {
  return <span className="loading" role="status"><LoaderCircle className="animate-spin" size={18} />{label}</span>;
}
