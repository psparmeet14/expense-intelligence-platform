import { ANSWER_MS, isHome, SIGNED_OUT, UNREACHED } from '../lib/home.js';

// The one fetch path for all API traffic (Phase 6). Everything the session-auth
// flow needs lives here so the endpoint modules stay one-liners:
//   - credentials always included (session + XSRF cookies)
//   - CSRF cookie -> X-XSRF-TOKEN header on every non-GET, read fresh per call
//     (the server ROTATES the token at login — caching it breaks the first write)
//   - RFC-7807 ProblemDetail parsing with `.status` on the thrown Error
//   - telling "couldn't reach the server" (`.unreachable`) from an answer that says no
// In dev the API is cross-origin (:5173 -> :8080); the prod build sets
// VITE_API_BASE='' for same-origin behind the reverse proxy.
export const API_BASE = import.meta.env.VITE_API_BASE ?? 'http://localhost:8080';

function readCookie(name) {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
  return match ? decodeURIComponent(match[1]) : null;
}

/** Nobody answered: no connection, not in time, or Tailscale saying the app behind it is down. */
function cantReach(message) {
  const err = new Error(isHome() ? "Can't reach your Mac. Is it awake?" : message);
  err.unreachable = true;
  if (isHome()) window.dispatchEvent(new Event(UNREACHED));
  return err;
}

async function problemError(res, path) {
  if (res.status === 502 || res.status === 504) return cantReach(`${res.status} ${res.statusText}`);
  // At the sign-in itself a 401 is about the password.
  if (isHome() && res.status === 401 && path !== '/api/auth/login') window.dispatchEvent(new Event(SIGNED_OUT));
  let detail = isHome() && res.status >= 500 ? 'Something went wrong on your Mac.' : `${res.status} ${res.statusText}`;
  try {
    const problem = await res.json();
    if (problem.detail) detail = problem.detail;
  } catch { /* non-JSON body — keep the status line */ }
  const err = new Error(detail);
  err.status = res.status;
  return err;
}

/**
 * `form: {...}` sends x-www-form-urlencoded (the login endpoint is Spring Security's
 * form-login filter); `body: {...}` sends JSON. 204 resolves to null. `timeoutMs` gives up on an
 * answer that takes longer, as unreachable; giving up through `signal` stays an AbortError. In the
 * home build everything has a limit, because a sleeping Mac doesn't refuse, it just never answers.
 */
export async function apiFetch(path, { signal, timeoutMs, ...request } = {}) {
  timeoutMs ??= isHome() ? ANSWER_MS : undefined;
  if (!timeoutMs) return send(path, request, signal);
  const ctrl = new AbortController();
  const stop = () => ctrl.abort();
  if (signal?.aborted) stop();
  signal?.addEventListener('abort', stop);
  let late = false;
  const timer = setTimeout(() => { late = true; stop(); }, timeoutMs);
  try {
    return await send(path, request, ctrl.signal);
  } catch (err) {
    throw late && err.name === 'AbortError' ? cantReach('No answer in time') : err;
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener('abort', stop);
  }
}

async function send(path, { method = 'GET', body, form }, signal) {
  const headers = {};
  let payload;
  if (form) {
    payload = new URLSearchParams(form);
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  if (method !== 'GET') {
    const token = readCookie('XSRF-TOKEN');
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  try {
    const res = await fetch(API_BASE + path, { method, credentials: 'include', headers, body: payload, signal });
    if (!res.ok) throw await problemError(res, path);
    return res.status === 204 ? null : await res.json();
  } catch (err) {
    // Every browser reports a failed connection, halfway through the answer included, as a TypeError.
    throw err instanceof TypeError ? cantReach(err.message) : err;
  }
}
