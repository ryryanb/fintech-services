import { useEffect, useState, type FormEvent } from 'react';
import { clearAccessToken, setAccessToken, SESSION_EXPIRED_EVENT, SESSION_EXPIRED_MESSAGE } from './authSession';
import UserProfile from './UserProfile';
import ProtectedRoute from './ProtectedRoute';
import FinancialAccounts from './FinancialAccounts';
import AddFinancialAccount from './AddFinancialAccount';
import FinancialTransactions from './FinancialTransactions';
import RecordTransaction from './RecordTransaction';
import TransactionDetails from './TransactionDetails';
import SpendingCategories from './SpendingCategories';
import PaymentForm from './PaymentForm';
import PaymentCompletion from './PaymentCompletion';
import PaymentStatus from './PaymentStatus';
import FinanceAssistant from './FinanceAssistant';
import FinancialNotifications from './FinancialNotifications';

type LoginFormProps = {
  onCreateAccount: () => void;
};

function BrandMark() {
  return (
    <span className="brand-mark" aria-hidden="true">
      <svg viewBox="0 0 32 32" fill="none">
        <path d="M7 23.5V8.5h4.2l4.8 7.1 4.8-7.1H25v15h-4.4v-8.1L16 22l-4.6-6.6v8.1H7Z" fill="currentColor" />
      </svg>
    </span>
  );
}

function LockIcon() {
  return (
    <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
      <rect x="4.25" y="8.5" width="11.5" height="8.25" rx="2" stroke="currentColor" strokeWidth="1.5" />
      <path d="M6.75 8.5V6a3.25 3.25 0 0 1 6.5 0v2.5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
      <path d="M10 11.75v1.75" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
    </svg>
  );
}

export default function LoginForm({ onCreateAccount }: LoginFormProps) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [passwordVisible, setPasswordVisible] = useState(false);
  const [notice, setNotice] = useState('');
  const [noticeIsError, setNoticeIsError] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [currentPath, setCurrentPath] = useState(window.location.pathname);

  useEffect(() => {
    function onExpired() {
      setIsAuthenticated(false);
      setPassword('');
      setSubmitting(false);
      setNoticeIsError(true);
      setNotice(SESSION_EXPIRED_MESSAGE);
      window.history.replaceState(null, '', '/login');
      setCurrentPath('/login');
    }
    window.addEventListener(SESSION_EXPIRED_EVENT, onExpired);
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, onExpired);
  }, []);

  useEffect(() => {
    function syncPath() {
      const path = window.location.pathname;
      if (!isAuthenticated && (['/profile', '/accounts', '/accounts/new', '/transactions', '/transactions/new', '/categories', '/notifications', '/assistant', '/payments/new', '/payments/complete', '/payments/status'].includes(path) || /^\/transactions\/[^/]+$/.test(path))) {
        window.history.replaceState(null, '', '/login');
        setCurrentPath('/login');
        return;
      }
      setCurrentPath(path);
    }

    syncPath();
    window.addEventListener('popstate', syncPath);
    return () => window.removeEventListener('popstate', syncPath);
  }, [isAuthenticated]);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNotice('');
    setNoticeIsError(false);
    setSubmitting(true);

    try {
      const response = await fetch('/api/auth/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email: email.trim(), password }),
      });

      const payload: unknown = await response.json().catch(() => null);

      if (!response.ok) {
        if (response.status === 401) {
          throw new Error('Invalid email or password. Check your details and try again.');
        }
        if (response.status === 400) {
          throw new Error('Enter a valid email address and password.');
        }
        throw new Error('We could not sign you in right now. Please try again.');
      }

      if (
        typeof payload !== 'object' ||
        payload === null ||
        !('accessToken' in payload) ||
        typeof payload.accessToken !== 'string' ||
        !payload.accessToken ||
        !('tokenType' in payload) ||
        typeof payload.tokenType !== 'string' ||
        !('expiresIn' in payload) ||
        typeof payload.expiresIn !== 'number'
      ) {
        throw new Error('The sign-in service returned an unexpected response. Please try again.');
      }

      setAccessToken(payload.accessToken, payload.expiresIn);
      setIsAuthenticated(true);
      const pendingPayment = sessionStorage.getItem('pendingPaypalPayment');
      const pendingStripe = sessionStorage.getItem('pendingStripePayment');
      if (pendingPayment) {
        window.history.pushState(null, '', '/payments/complete');
        setCurrentPath('/payments/complete');
      } else if (pendingStripe) {
        window.history.pushState(null, '', '/payments/status');
        setCurrentPath('/payments/status');
      } else {
        window.history.pushState(null, '', '/profile');
        setCurrentPath('/profile');
      }
      setPassword('');
      setNotice('');
    } catch (error) {
      setNoticeIsError(true);
      setNotice(
        error instanceof TypeError
          ? 'Unable to reach the sign-in service. Check that the backend is running and try again.'
          : error instanceof Error
            ? error.message
            : 'We could not sign you in right now. Please try again.',
      );
    } finally {
      setSubmitting(false);
    }
  }


  if (currentPath === '/payment/success') {
    const params = new URLSearchParams(window.location.search);
    const paymentId = params.get('payment_id');
    return (
      <main className="page-shell login-page"><section className="form-panel login-form-panel"><div className="form-card login-card">
        <div className="form-heading"><div className="form-step">STRIPE CHECKOUT</div><h2>Checkout returned</h2>
          <p>Sign in to view the payment status. The payment is considered successful only after a verified Stripe webhook.</p></div>
        <button className="submit-button" type="button" onClick={() => {
          if (paymentId) sessionStorage.setItem('pendingStripePayment', paymentId);
          window.history.replaceState(null, '', '/login'); setCurrentPath('/login');
        }}>Continue to sign in <span aria-hidden="true">→</span></button>
      </div></section></main>
    );
  }

  if (currentPath === '/payment/paypal/return' || currentPath === '/payment/paypal/cancel') {
    const wasCancelled = currentPath.endsWith('/cancel');
    const params = new URLSearchParams(window.location.search);
    const paymentId = params.get('paymentId');
    const orderId = params.get('token');
    return (
      <main className="page-shell login-page">
        <section className="form-panel login-form-panel">
          <div className="form-card login-card">
            <div className="form-heading">
              <div className="form-step">PAYPAL SANDBOX</div>
              <h2>{wasCancelled ? 'Checkout cancelled' : 'Approval received'}</h2>
              <p>{wasCancelled
                ? 'You cancelled the PayPal approval process. No payment was captured.'
                : 'Sign in again to securely capture and verify your approved PayPal order.'}</p>
            </div>
            <button className="submit-button" type="button" onClick={() => {
              if (!wasCancelled && paymentId && orderId) {
                sessionStorage.setItem('pendingPaypalPayment', JSON.stringify({ paymentId, orderId }));
              }
              window.history.replaceState(null, '', '/login');
              setCurrentPath('/login');
            }}>Continue to sign in <span aria-hidden="true">→</span></button>
          </div>
        </section>
      </main>
    );
  }

  const transactionDetailsMatch = currentPath.match(/^\/transactions\/([^/]+)$/);

  if (isAuthenticated && transactionDetailsMatch && transactionDetailsMatch[1] !== 'new') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <TransactionDetails
          transactionId={decodeURIComponent(transactionDetailsMatch[1])}
          onBackToTransactions={() => {
            window.history.pushState(null, '', '/transactions');
            setCurrentPath('/transactions');
          }}
          onViewAccounts={() => {
            window.history.pushState(null, '', '/accounts');
            setCurrentPath('/accounts');
          }}
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/notifications') {
    return <ProtectedRoute isAuthenticated={isAuthenticated}>
      <FinancialNotifications
        onBack={() => { window.history.pushState(null, '', '/profile'); setCurrentPath('/profile'); }}
        onSignOut={() => { clearAccessToken(); setIsAuthenticated(false); window.history.replaceState(null, '', '/login'); setCurrentPath('/login'); }}
      />
    </ProtectedRoute>;
  }

  if (isAuthenticated && currentPath === '/assistant') {
    return <ProtectedRoute isAuthenticated={isAuthenticated}><FinanceAssistant onBack={() => { window.history.pushState(null, '', '/profile'); setCurrentPath('/profile'); }} onSignOut={() => { clearAccessToken(); setIsAuthenticated(false); window.history.replaceState(null, '', '/login'); setCurrentPath('/login'); }} /></ProtectedRoute>;
  }

  if (isAuthenticated && currentPath === '/categories') {
    return <ProtectedRoute isAuthenticated={isAuthenticated}><SpendingCategories onBack={() => { window.history.pushState(null, '', '/transactions'); setCurrentPath('/transactions'); }} onSignOut={() => { clearAccessToken(); setIsAuthenticated(false); window.history.replaceState(null, '', '/login'); setCurrentPath('/login'); }} /></ProtectedRoute>;
  }

  if (isAuthenticated && currentPath === '/payments/status') {
    const paymentId = sessionStorage.getItem('pendingStripePayment') ?? '';
    if (!paymentId) return <main className="page-shell login-page"><section className="form-panel login-form-panel"><div className="form-card login-card"><h2>No pending payment</h2><button className="submit-button" type="button" onClick={() => { window.history.replaceState(null, '', '/transactions'); setCurrentPath('/transactions'); }}>Return to transactions</button></div></section></main>;
    return <ProtectedRoute isAuthenticated={isAuthenticated}><PaymentStatus paymentId={paymentId} onDone={() => { window.history.replaceState(null, '', '/transactions'); setCurrentPath('/transactions'); }} /></ProtectedRoute>;
  }

  if (isAuthenticated && currentPath === '/payments/complete') {
    const pending = sessionStorage.getItem('pendingPaypalPayment');
    let details: { paymentId?: string; orderId?: string } = {};
    try { details = pending ? JSON.parse(pending) as { paymentId?: string; orderId?: string } : {}; } catch { /* invalid session data */ }
    if (!details.paymentId || !details.orderId) {
      return <main className="page-shell login-page"><section className="form-panel login-form-panel"><div className="form-card login-card"><h2>No pending payment</h2><p>There is no PayPal payment waiting to be completed.</p><button className="submit-button" type="button" onClick={() => { window.history.replaceState(null, '', '/transactions'); setCurrentPath('/transactions'); }}>Return to transactions</button></div></section></main>;
    }
    return <ProtectedRoute isAuthenticated={isAuthenticated}><PaymentCompletion paymentId={details.paymentId} orderId={details.orderId} onDone={() => { window.history.replaceState(null, '', '/transactions'); setCurrentPath('/transactions'); }} /></ProtectedRoute>;
  }

  if (isAuthenticated && currentPath === '/payments/new') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <PaymentForm
          onBackToTransactions={() => { window.history.pushState(null, '', '/transactions'); setCurrentPath('/transactions'); }}
          onViewAccounts={() => { window.history.pushState(null, '', '/accounts'); setCurrentPath('/accounts'); }}
          onSignOut={() => { clearAccessToken(); setIsAuthenticated(false); window.history.replaceState(null, '', '/login'); setCurrentPath('/login'); }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/transactions/new') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <RecordTransaction
          onManageCategories={() => { window.history.pushState(null, '', '/categories'); setCurrentPath('/categories'); }}
          onBackToTransactions={() => {
            window.history.pushState(null, '', '/transactions');
            setCurrentPath('/transactions');
          }}
          onViewAccounts={() => {
            window.history.pushState(null, '', '/accounts');
            setCurrentPath('/accounts');
          }}
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/transactions') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <FinancialTransactions
          onManageCategories={() => { window.history.pushState(null, '', '/categories'); setCurrentPath('/categories'); }}
          onBackToProfile={() => {
            window.history.pushState(null, '', '/profile');
            setCurrentPath('/profile');
          }}
          onViewAccounts={() => {
            window.history.pushState(null, '', '/accounts');
            setCurrentPath('/accounts');
          }}
          onRecordTransaction={() => {
            window.history.pushState(null, '', '/transactions/new');
            setCurrentPath('/transactions/new');
          }}
          onInitiatePayment={() => {
            window.history.pushState(null, '', '/payments/new');
            setCurrentPath('/payments/new');
          }}
          onViewTransaction={(transactionId) => {
            window.history.pushState(null, '', `/transactions/${encodeURIComponent(transactionId)}`);
            setCurrentPath(`/transactions/${encodeURIComponent(transactionId)}`);
          }}
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/accounts/new') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <AddFinancialAccount
          onBackToAccounts={() => {
            window.history.pushState(null, '', '/accounts');
            setCurrentPath('/accounts');
          }}
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/accounts') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <FinancialAccounts
          onBackToProfile={() => {
            window.history.pushState(null, '', '/profile');
            setCurrentPath('/profile');
          }}
          onAddAccount={() => {
            window.history.pushState(null, '', '/accounts/new');
            setCurrentPath('/accounts/new');
          }}
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
        />
      </ProtectedRoute>
    );
  }

  if (isAuthenticated && currentPath === '/profile') {
    return (
      <ProtectedRoute isAuthenticated={isAuthenticated}>
        <UserProfile
          onSignOut={() => {
            clearAccessToken();
            setIsAuthenticated(false);
            window.history.replaceState(null, '', '/login');
            setCurrentPath('/login');
          }}
          onViewAccounts={() => {
            window.history.pushState(null, '', '/accounts');
            setCurrentPath('/accounts');
          }}
          onViewTransactions={() => {
            window.history.pushState(null, '', '/transactions');
            setCurrentPath('/transactions');
          }}
          onViewNotifications={() => {
            window.history.pushState(null, '', '/notifications');
            setCurrentPath('/notifications');
          }}
          onAskAI={() => {
            window.history.pushState(null, '', '/assistant');
            setCurrentPath('/assistant');
          }}
        />
      </ProtectedRoute>
    );
  }

  return (
    <main className="page-shell login-page">
      <header className="topbar">
        <a className="brand" href="/" aria-label="Fintech home" onClick={(event) => { event.preventDefault(); window.history.pushState(null, '', '/'); onCreateAccount(); }}>
          <BrandMark />
          <span>fintech<span className="brand-period">.</span></span>
        </a>
        <div className="topbar-prompt">
          New to Fintech? <button className="text-link" type="button" onClick={onCreateAccount}>Create account</button>
        </div>
      </header>

      <div className="login-layout">
        <section className="login-intro" aria-labelledby="login-intro-title">
          <span className="eyebrow"><span className="eyebrow-dot" /> WELCOME BACK</span>
          <h1 id="login-intro-title">Good to see <span>you again.</span></h1>
          <p className="intro-copy">Sign in to pick up where you left off and keep your financial life moving forward.</p>
          <div className="login-trust-note">
            <span className="benefit-icon"><LockIcon /></span>
            <div>
              <strong>Your account, protected</strong>
              <span>Your sign-in details stay private and secure.</span>
            </div>
          </div>
        </section>

        <section className="form-panel login-form-panel" aria-labelledby="login-title">
          <div className="form-card login-card">
            <div className="form-heading">
              <div className="form-step">YOUR FINANCIAL SPACE</div>
              <h2 id="login-title">Sign in</h2>
              <p>Enter your account details to continue.</p>
            </div>

            <form onSubmit={handleSubmit}>
              <div className="field">
                <label htmlFor="login-email">Email address</label>
                <div className="input-wrap">
                  <svg className="input-icon" viewBox="0 0 20 20" fill="none" aria-hidden="true">
                    <rect x="2.5" y="4" width="15" height="12" rx="2" stroke="currentColor" strokeWidth="1.5" />
                    <path d="m3.5 5 6.5 5 6.5-5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
                  </svg>
                  <input id="login-email" name="email" type="email" autoComplete="username" placeholder="you@example.com" required value={email} onChange={(event) => { setEmail(event.currentTarget.value); setNotice(''); setNoticeIsError(false); }} />
                </div>
              </div>

              <div className="field">
                <div className="label-row">
                  <label htmlFor="login-password">Password</label>
                  <a className="subtle-link" href="#forgot-password" onClick={(event) => { event.preventDefault(); setNotice('Password recovery will be available in a follow-up story.'); }}>Forgot password?</a>
                </div>
                <div className="input-wrap">
                  <svg className="input-icon" viewBox="0 0 20 20" fill="none" aria-hidden="true">
                    <rect x="3.5" y="8.5" width="13" height="9" rx="2" stroke="currentColor" strokeWidth="1.5" />
                    <path d="M6 8.5V6a4 4 0 0 1 8 0v2.5" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
                  </svg>
                  <input id="login-password" name="password" type={passwordVisible ? 'text' : 'password'} autoComplete="current-password" placeholder="Enter your password" required value={password} onChange={(event) => { setPassword(event.currentTarget.value); setNotice(''); setNoticeIsError(false); }} />
                  <button className="password-toggle" type="button" onClick={() => setPasswordVisible((visible) => !visible)} aria-label={passwordVisible ? 'Hide password' : 'Show password'}>
                    {passwordVisible ? (
                      <svg viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="M2.5 10s2.7-5 7.5-5 7.5 5 7.5 5-2.7 5-7.5 5-7.5-5-7.5-5Z" stroke="currentColor" strokeWidth="1.5"/><circle cx="10" cy="10" r="2.2" stroke="currentColor" strokeWidth="1.5"/><path d="m3 3 14 14" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round"/></svg>
                    ) : (
                      <svg viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="M2.5 10s2.7-5 7.5-5 7.5 5 7.5 5-2.7 5-7.5 5-7.5-5-7.5-5Z" stroke="currentColor" strokeWidth="1.5"/><circle cx="10" cy="10" r="2.2" stroke="currentColor" strokeWidth="1.5"/></svg>
                    )}
                  </button>
                </div>
              </div>

              <button className="submit-button" type="submit" disabled={submitting}>{submitting ? 'Signing in…' : 'Sign in'} <span aria-hidden="true">→</span></button>
              {notice && <p className={noticeIsError ? 'form-notice form-notice-error' : 'form-notice'} role="status" aria-live="polite">{notice}</p>}
            </form>

            <div className="security-note"><LockIcon /><span>Your details are kept private and secure.</span></div>
          </div>
          <footer className="form-footer">© 2026 Fintech Services <span aria-hidden="true">·</span> Made for a more confident financial future</footer>
        </section>
      </div>
    </main>
  );
}
