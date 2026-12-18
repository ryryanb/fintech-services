import { useCallback, useEffect, useState } from 'react';
import { authenticatedFetch } from './authSession';

export type Notification = {
  id: string;
  paymentId: string;
  eventType: 'PAYMENT_SUCCEEDED' | 'PAYMENT_FAILED' | 'PAYMENT_CANCELLED';
  title: string;
  message: string;
  createdAt: string;
  readAt: string | null;
};

export default function FinancialNotifications({
  onBack, onSignOut,
}: { onBack: () => void; onSignOut: () => void }) {
  const [items, setItems] = useState<Notification[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const refresh = useCallback(async (signal?: AbortSignal) => {
    setLoading(true);
    setError('');
    try {
      const response = await authenticatedFetch('/api/notifications?limit=50', { signal });
      if (!response.ok) throw new Error('Could not load notifications. Please try again.');
      const data: unknown = await response.json();
      if (!Array.isArray(data)) throw new Error('Invalid notification response.');
      setItems(data as Notification[]);
    } catch (cause) {
      if (signal?.aborted) return;
      setError(cause instanceof Error ? cause.message : 'Could not load notifications.');
    } finally {
      if (!signal?.aborted) setLoading(false);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void refresh(controller.signal);
    return () => controller.abort();
  }, [refresh]);

  async function markRead(id: string) {
    setBusy(true);
    setError('');
    try {
      const response = await authenticatedFetch(`/api/notifications/${encodeURIComponent(id)}/read`, {
        method: 'PATCH',
      });
      if (!response.ok) throw new Error('Unable to mark notification as read.');
      const updated = await response.json() as Notification;
      setItems(current => current.map(item => item.id === updated.id ? updated : item));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Unable to update notification.');
    } finally {
      setBusy(false);
    }
  }

  async function markAllRead() {
    setBusy(true);
    setError('');
    try {
      const response = await authenticatedFetch('/api/notifications/read-all', { method: 'POST' });
      if (!response.ok) throw new Error('Unable to mark notifications as read.');
      setItems(current => current.map(item => ({ ...item, readAt: item.readAt ?? new Date().toISOString() })));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Unable to update notifications.');
    } finally {
      setBusy(false);
    }
  }

  const unread = items.filter(item => !item.readAt).length;
  return (
    <main className="page-shell">
      <header className="topbar">
        <strong>fintech.</strong>
        <nav className="topbar-prompt profile-nav-actions" aria-label="Main navigation">
          <button className="text-link" type="button" onClick={onBack}>Profile</button>
          <button className="text-link" type="button" onClick={onSignOut}>Sign out</button>
        </nav>
      </header>
      <section className="record-transaction-content" aria-labelledby="notification-title">
        <div className="transactions-heading">
          <div>
            <span className="eyebrow">FINANCIAL ACTIVITY</span>
            <h1 id="notification-title">Notifications<span>.</span></h1>
            <p className="intro-copy">Verified payment updates associated with your account.</p>
          </div>
          <button className="secondary-button" disabled={loading || busy || unread === 0}
            onClick={() => void markAllRead()} type="button">Mark all as read ({unread})</button>
        </div>
        {error && <p className="record-feedback record-feedback-error" role="alert">{error}</p>}
        {loading ? <p role="status">Loading notifications…</p> :
          items.length === 0 ? <p role="status">No financial notifications yet.</p> :
          <div className="form-card" role="list">
            {items.map(item => (
              <div role="listitem" key={item.id} style={{ padding: '1rem 0', borderBottom: '1px solid #ddd' }}>
                <strong>{item.readAt ? '' : '● '}{item.title}</strong>
                <p>{item.message}</p>
                <small>{new Date(item.createdAt).toLocaleString()}</small>
                {!item.readAt &&
                  <button className="text-link" type="button" disabled={busy}
                    onClick={() => void markRead(item.id)}> Mark as read</button>}
              </div>
            ))}
          </div>}
        <button className="secondary-button" type="button" onClick={() => void refresh()} disabled={loading || busy}>Refresh notifications</button>
      </section>
    </main>
  );
}
