import { vi } from 'vitest';

/**
 * Test-only: a fetch mock that routes each API path to a canned response. Keys are a path
 * ('/api/months'), a path with its query, or 'METHOD /path'. An entry with `status` ≥ 400
 * answers as an error with `detail`. Unknown paths answer `{}`.
 */
export function routeFetch(map) {
  return vi.fn((url, opts) => {
    const full = String(url).replace('http://localhost:8080', '');
    const path = full.split('?')[0];
    const method = opts?.method || 'GET';
    const entry = map[`${method} ${full}`] ?? map[full] ?? map[`${method} ${path}`] ?? map[path];
    if (entry === undefined) return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({}) });
    if (entry && entry.status && entry.status >= 400) {
      return Promise.resolve({ ok: false, status: entry.status, statusText: 'err',
        json: () => Promise.resolve({ detail: entry.detail || 'error' }) });
    }
    const body = entry && entry.body !== undefined ? entry.body : entry;
    return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
  });
}
