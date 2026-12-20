import { useState } from 'react';
import { Bell, Check } from 'lucide-react';
import { useApiQuery } from '../hooks/useApiQuery';
import { errorMessage, privateRequest } from '../services/api';
import { shortDate } from '../utils/finance';
import { LoadingSpinner } from './LoadingSpinner';

export function NotificationPanel() {
  const [revision, setRevision] = useState(0);
  const [pending, setPending] = useState(null);
  const [message, setMessage] = useState('');
  const notifications = useApiQuery('/notifications', revision);
  const reload = () => setRevision((value) => value + 1);

  async function read(id) {
    setPending(id);
    setMessage('');
    try {
      await privateRequest({ method: 'PATCH', url: '/notifications/' + id + '/read' });
      reload();
    } catch (error) {
      setMessage(errorMessage(error));
    } finally {
      setPending(null);
    }
  }

  return <main className="workspace">
    <h1>Notifications</h1>
    <p className="section-intro">Budget alerts and account updates.</p>
    {message && <p className="error-banner" role="alert">{message}</p>}
    {notifications.loading ? <div className="table-empty"><LoadingSpinner label="Loading notifications…" /></div> :
      notifications.error ? <div className="data-panel"><p className="error-banner" role="alert">{notifications.error}</p>
        <button className="secondary-button" onClick={reload}>Retry</button></div> :
        !notifications.data.length ? <section className="overview-card"><Bell size={25} /><h2>No notifications yet</h2></section> :
          <section className="data-panel"><ul className="notification-list">
            {notifications.data.map((item) => <li key={item.id}>
              <div><h2>{item.title}</h2><p>{item.message}</p><time dateTime={item.createdAt}>{shortDate.format(new Date(item.createdAt))}</time></div>
              {!item.read && <button className="secondary-button" disabled={pending === item.id}
                onClick={() => read(item.id)}><Check size={16} />Mark as read</button>}
            </li>)}
          </ul></section>}
  </main>;
}
