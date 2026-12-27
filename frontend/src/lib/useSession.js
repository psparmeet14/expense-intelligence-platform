import { useCallback, useEffect, useRef, useState } from 'react';
import { fetchMe, logout } from '../api/auth.js';
import { isHome } from './home.js';
import { forgetKept } from './kept.js';
import { sendWaiting } from './outbox.js';

const SLOW_MS = 500;         // before saying that the Mac is taking its time
const AGAIN_MS = 2000;       // a phone's connection is often not back yet when the app is
const EVERY_MS = 30000;

/**
 * Who is signed in, and in the home build (Phase 13.4 part B) whether the Mac can be reached:
 * `reach` is 'ok', 'slow' (still asking) or 'down'. Elsewhere it's always 'ok', and a server that
 * doesn't answer looks signed out, as before.
 *
 * The home build asks again when the app comes back to the front, when the phone is back online, and
 * every 30 seconds while the Mac is out of reach. Each time it answers, what's waiting is sent.
 * `returns` counts the times the figures should be read again because the app or the Mac came back;
 * `arrived` is `{ count }`, new each time waiting entries got there. `version` changes with who is
 * signed in.
 */
export function useSession() {
  const [auth, setAuth] = useState({ loading: true, authenticated: false });
  const [version, setVersion] = useState(0);
  const [reach, setReach] = useState('ok');
  const [returns, setReturns] = useState(0);
  const [arrived, setArrived] = useState(null);
  const reachRef = useRef(reach); reachRef.current = reach;
  const asking = useRef(null);

  const send = useCallback(async () => {
    const count = isHome() ? await sendWaiting().catch(() => 0) : 0;
    if (count > 0) setArrived({ count });
  }, []);

  /** Asks the server who this is, `tries` times; true when it answered and knows. */
  const check = useCallback((tries = 1) => {
    asking.current ??= (async () => {
      const slow = isHome() ? setTimeout(() => setReach((r) => (r === 'ok' ? 'slow' : r)), SLOW_MS) : null;
      try {
        for (let left = tries; ; left -= 1) {
          try {
            const me = await fetchMe();
            setAuth({ loading: false, ...me });
            setReach('ok');
            if (me.authenticated) send();
            return me.authenticated;
          } catch (err) {
            if (!isHome() || !err.unreachable) {
              setAuth({ loading: false, authenticated: false });
              setReach('ok');
              return false;
            }
            if (left <= 1) {
              setAuth((a) => ({ ...a, loading: false }));
              setReach('down');
              return false;
            }
            await new Promise((resolve) => { setTimeout(resolve, AGAIN_MS); });
          }
        }
      } finally {
        clearTimeout(slow);
        asking.current = null;
      }
    })();
    return asking.current;
  }, [send]);

  /** The app or the Mac is back. Two tries by default, so one hiccup doesn't take the page away. */
  const back = useCallback(async (tries = 2) => { if (await check(tries)) setReturns((n) => n + 1); }, [check]);

  // The mount-time ask doubles as the CSRF-cookie bootstrap; so does the one after signing in or out.
  useEffect(() => { check(); }, [check, version]);

  useEffect(() => {
    if (!isHome()) return undefined;
    const visible = () => document.visibilityState === 'visible';
    const onBack = () => { if (visible()) back(); };
    const tick = setInterval(() => {
      if (!visible()) return;
      if (reachRef.current === 'down') back(1); else send();
    }, EVERY_MS);
    document.addEventListener('visibilitychange', onBack);
    window.addEventListener('online', onBack);
    return () => {
      clearInterval(tick);
      document.removeEventListener('visibilitychange', onBack);
      window.removeEventListener('online', onBack);
    };
  }, [back, send]);

  const signedIn = useCallback((me) => { setArrived(null); setAuth({ loading: false, ...me }); setVersion((v) => v + 1); }, []);
  const signOut = useCallback(() => logout().catch(() => {}).finally(() => {
    forgetKept();             // what's waiting stays: it's the only copy, and goes after the next sign-in
    setArrived(null);
    setAuth({ loading: true, authenticated: false });
    setVersion((v) => v + 1);
  }), []);

  return { auth, version, reach, returns, arrived, back, signedIn, signOut };
}
