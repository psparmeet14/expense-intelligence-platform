// The one fetch path for all API traffic (Phase 6). Everything the session-auth
// flow needs lives here so the endpoint modules stay one-liners:
//   - credentials always included (session + XSRF cookies)
//   - CSRF cookie -> X-XSRF-TOKEN header on every non-GET, read fresh per call
//     (the server ROTATES the token at login — caching it breaks the first write)
//   - RFC-7807 ProblemDetail parsing with `.status` on the thrown Error
// In dev the API is cross-origin (:5173 -> :8080); the prod build sets
// VITE_API_BASE='' for same-origin behind the reverse proxy.
export const API_BASE = import.meta.env.VITE_API_BASE ?? 'http://localhost:8080';

function readCookie(name) {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
  return match ? decodeURIComponent(match[1]) : null;
}

async function problemError(res) {
  let detail = `${res.status} ${res.statusText}`;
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
 * form-login filter); `body: {...}` sends JSON. 204 resolves to null.
 */
export async function apiFetch(path, { method = 'GET', body, form, signal } = {}) {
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
  const res = await fetch(API_BASE + path, {
    method,
    credentials: 'include',
    headers,
    body: payload,
    signal,
  });
  if (!res.ok) throw await problemError(res);
  return res.status === 204 ? null : res.json();
}
