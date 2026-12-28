import { useState } from 'react';
import { login, loginAsDemo } from '../api/auth.js';
import { isHome } from '../lib/home.js';
import { useWaiting } from '../lib/outbox.js';
import { caption, card, field, mainButton, off, plainButton } from '../lib/ui.js';

const box = { ...field, marginTop: 4 };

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
    <div style={{ minHeight: '100dvh', display: 'grid', placeItems: 'center', WebkitFontSmoothing: 'antialiased' }}>
      <form onSubmit={submit} style={{ ...card, padding: '28px 30px', width: 'min(340px, 92vw)' }}>
        <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.14em', textTransform: 'uppercase', color: 'var(--muted)' }}>{isHome() ? 'Expenses' : 'Personal Finance'}</div>
        <h1 style={{ margin: '6px 0 18px', fontSize: 22, fontWeight: 700, letterSpacing: '-0.01em' }}>Sign in</h1>

        {demoLogin && (
          <>
            <button type="button" onClick={tryDemo} disabled={busy}
                    style={{ ...mainButton, width: '100%', padding: '11px 0', fontSize: 16, ...(busy ? off : null) }}>
              Try the demo
            </button>
            <div style={{ marginTop: 8, fontSize: 13, color: 'var(--muted)' }}>
              No sign-up. Read-only, synthetic data — browse, ask questions, check the Advisor.
            </div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 10, margin: '20px 0 14px', fontSize: 12, color: 'var(--muted)' }}>
              <span style={{ flex: 1, height: 1, background: 'var(--track)' }} />
              or sign in
              <span style={{ flex: 1, height: 1, background: 'var(--track)' }} />
            </div>
          </>
        )}

        <label style={caption}>
          Username
          <input style={box} value={username} onChange={(e) => setUsername(e.target.value)}
                 autoComplete="username" autoFocus={!demoLogin} />
        </label>
        <label style={{ ...caption, display: 'block', marginTop: 14 }}>
          Password
          <input style={box} type="password" value={password} onChange={(e) => setPassword(e.target.value)}
                 autoComplete="current-password" />
        </label>

        {error && (
          <div role="alert" style={{ marginTop: 12, fontSize: 13, color: 'var(--over)' }}>{error}</div>
        )}

        <button type="submit" disabled={busy || !username || !password}
                style={{ ...(demoLogin ? plainButton : mainButton), marginTop: 18, width: '100%', ...(busy || !username || !password ? off : null) }}>
          {busy ? 'Signing in…' : 'Sign in'}
        </button>

        {isHome() && waiting > 0 && (
          <div style={{ marginTop: 14, fontSize: 13, color: 'var(--heading-text)' }}>
            {waiting} waiting to be sent. Sign in to send {waiting === 1 ? 'it' : 'them'}.
          </div>
        )}
        {!demoLogin && !isHome() && (
          <div style={{ marginTop: 14, fontSize: 13, color: 'var(--muted)' }}>
            Demo access is read-only — browsing and questions work, edits are disabled.
            {import.meta.env.VITE_DEMO_BADGE ? ' All data shown is synthetic.' : ''}
          </div>
        )}
      </form>
    </div>
  );
}
