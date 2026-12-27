import { apiFetch } from './http.js';
import { isHome, REACH_MS } from '../lib/home.js';

/**
 * Session auth (Phase 6). `fetchMe` always resolves 200 — the app branches on
 * `.authenticated` (with security disabled the backend reports a synthetic owner, so
 * dev never sees a login). The mount-time fetchMe also plants the XSRF-TOKEN cookie
 * the login POST needs.
 */
export const fetchMe = () => apiFetch('/api/auth/me', isHome() ? { timeoutMs: REACH_MS } : {});

/** Resolves to the identity JSON on 200; throws with `.status` 401 on bad credentials. */
export const login = (username, password) =>
  apiFetch('/api/auth/login', { method: 'POST', form: { username, password } });

/**
 * Phase 9 "Try the demo": one POST, no credentials — the server signs the session in as the
 * read-only demo account. Only offered when /api/auth/me reports `demoLogin: true`.
 */
export const loginAsDemo = () => apiFetch('/api/auth/demo', { method: 'POST' });

/** Server returns 204 and kills the session. */
export const logout = () => apiFetch('/api/auth/logout', { method: 'POST', ...(isHome() ? { timeoutMs: REACH_MS } : {}) });
