import { useState } from 'react';
import { login, loginAsDemo } from '../api/auth.js';
import { isHome } from '../lib/home.js';
import { useWaiting } from '../lib/outbox.js';

const field = {
  display: 'block', width: '100%', boxSizing: 'border-box', marginTop: 4,
  padding: '9px 11px', fontSize: 14, borderRadius: 9,
  border: '1px solid oklch(0.88 0.006 260)', background: '#fff',
  fontFamily: 'inherit', color: 'inherit',
};
const label = {
  fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase',
  color: 'oklch(0.6 0.012 260)',
};

/**
 * Session login (Phase 6). Rendered by App instead of the dashboard whenever
 * /api/auth/me says unauthenticated — which only happens under the `secure`
 * profile; dev boots report a synthetic owner and never see this.
 *
 * `demoLogin` (Phase 9): the server offers one-click demo sign-in, so visitors get a
 * "Try the demo" button up top and the password form becomes the owner's secondary path.
 *
 * The home build (Phase 13.4 part B) has no demo to mention; it says when entries wait for a sign-in.
 */
export default function Login({ onLogin, demoLogin = false }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const waiting = useWaiting().length;

  async function tryDemo() {
    setBusy(true);
    setError(null);
    try {
      onLogin(await loginAsDemo());
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const me = await login(username, password);
      onLogin(me);
    } catch (err) {
      setError(err.status === 401 ? 'Invalid username or password.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div style={{ fontFamily: "'Public Sans',system-ui,sans-serif", color: 'oklch(0.24 0.01 260)', background: 'oklch(0.985 0.003 255)', minHeight: '100dvh', display: 'grid', placeItems: 'center', WebkitFontSmoothing: 'antialiased' }}>
      <form onSubmit={submit} style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '28px 30px', width: 'min(340px, 92vw)', boxSizing: 'border-box' }}>
        <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.14em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' }}>{isHome() ? 'Expenses' : 'Personal Finance'}</div>
        <h1 style={{ margin: '6px 0 18px', fontSize: 22, fontWeight: 700, letterSpacing: '-0.01em' }}>Sign in</h1>

        {demoLogin && (
          <>
            <button type="button" onClick={tryDemo} disabled={busy}
                    style={{ width: '100%', padding: '11px 0', borderRadius: 9, fontSize: 15, fontWeight: 600, cursor: 'pointer', border: '1px solid transparent', background: 'oklch(0.28 0.02 260)', color: '#fff', opacity: busy ? 0.55 : 1 }}>
              Try the demo
            </button>
            <div style={{ marginTop: 8, fontSize: 12.5, color: 'oklch(0.52 0.012 260)' }}>
              No sign-up. Read-only, synthetic data — browse, ask questions, check the Advisor.
            </div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 10, margin: '20px 0 14px', fontSize: 12, color: 'oklch(0.6 0.012 260)' }}>
              <span style={{ flex: 1, height: 1, background: 'oklch(0.92 0.004 260)' }} />
              or sign in
              <span style={{ flex: 1, height: 1, background: 'oklch(0.92 0.004 260)' }} />
            </div>
          </>
        )}

        <label style={label}>
          Username
          <input style={field} value={username} onChange={(e) => setUsername(e.target.value)}
                 autoComplete="username" autoFocus={!demoLogin} />
        </label>
        <label style={{ ...label, display: 'block', marginTop: 14 }}>
          Password
          <input style={field} type="password" value={password} onChange={(e) => setPassword(e.target.value)}
                 autoComplete="current-password" />
        </label>

        {error && (
          <div role="alert" style={{ marginTop: 12, fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</div>
        )}

        <button type="submit" disabled={busy || !username || !password}
                style={{ marginTop: 18, width: '100%', padding: '9px 0', borderRadius: 9, fontSize: 14, fontWeight: 600, cursor: 'pointer', ...(demoLogin
                  ? { border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)' }
                  : { border: '1px solid transparent', background: 'oklch(0.28 0.02 260)', color: '#fff' }), opacity: busy || !username || !password ? 0.55 : 1 }}>
          {busy ? 'Signing in…' : 'Sign in'}
        </button>

        {isHome() && waiting > 0 && (
          <div style={{ marginTop: 14, fontSize: 13, color: 'oklch(0.42 0.09 75)' }}>
            {waiting} waiting to be sent. Sign in to send {waiting === 1 ? 'it' : 'them'}.
          </div>
        )}
        {!demoLogin && !isHome() && (
          <div style={{ marginTop: 14, fontSize: 12.5, color: 'oklch(0.52 0.012 260)' }}>
            Demo access is read-only — browsing and questions work, edits are disabled.
            {import.meta.env.VITE_DEMO_BADGE ? ' All data shown is synthetic.' : ''}
          </div>
        )}
      </form>
    </div>
  );
}
