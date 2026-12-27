import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { apiFetch } from './http.js';
import { login } from './auth.js';
import { changeEntry, deleteEntry } from './entry.js';
import { askQuery } from './query.js';

const ok = (json = {}, status = 200) =>
  Promise.resolve({ ok: true, status, json: () => Promise.resolve(json) });

function clearCookies() {
  document.cookie.split(';').forEach((c) => {
    const name = c.split('=')[0].trim();
    if (name) document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT`;
  });
}

describe('apiFetch (Phase 6 session/CSRF plumbing)', () => {
  beforeEach(() => {
    clearCookies();
    global.fetch = vi.fn(() => ok({}));
  });
  afterEach(() => vi.restoreAllMocks());

  it('always sends credentials so the session cookie flows', async () => {
    await apiFetch('/api/months');
    const [, opts] = global.fetch.mock.calls[0];
    expect(opts.credentials).toBe('include');
  });

  it('echoes the XSRF-TOKEN cookie as X-XSRF-TOKEN on writes only', async () => {
    document.cookie = 'XSRF-TOKEN=tok123';
    await apiFetch('/api/transactions', { method: 'POST', body: { a: 1 } });
    await apiFetch('/api/months');
    const [, postOpts] = global.fetch.mock.calls[0];
    const [, getOpts] = global.fetch.mock.calls[1];
    expect(postOpts.headers['X-XSRF-TOKEN']).toBe('tok123');
    expect(getOpts.headers['X-XSRF-TOKEN']).toBeUndefined();
  });

  it('reads the cookie fresh per call (server rotates the token at login)', async () => {
    document.cookie = 'XSRF-TOKEN=before';
    await apiFetch('/x', { method: 'POST', body: {} });
    document.cookie = 'XSRF-TOKEN=after';
    await apiFetch('/x', { method: 'POST', body: {} });
    expect(global.fetch.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBe('before');
    expect(global.fetch.mock.calls[1][1].headers['X-XSRF-TOKEN']).toBe('after');
  });

  it('serializes form bodies as urlencoded (the login endpoint)', async () => {
    await apiFetch('/api/auth/login', { method: 'POST', form: { username: 'u', password: 'p' } });
    const [, opts] = global.fetch.mock.calls[0];
    expect(opts.body).toBeInstanceOf(URLSearchParams);
    expect(opts.body.toString()).toBe('username=u&password=p');
    expect(opts.headers['Content-Type']).toBeUndefined();   // browser sets urlencoded itself
  });

  it('parses ProblemDetail into Error with .status and detail message', async () => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: false, status: 403, statusText: 'Forbidden',
      json: () => Promise.resolve({ detail: 'insufficient permissions' }),
    }));
    await expect(apiFetch('/api/transactions', { method: 'POST', body: {} }))
      .rejects.toMatchObject({ status: 403, message: 'insufficient permissions' });
  });

  it('resolves null on 204 (logout)', async () => {
    global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 204, json: () => Promise.reject(new Error('no body')) }));
    await expect(apiFetch('/api/auth/logout', { method: 'POST' })).resolves.toBeNull();
  });
});

describe('apiFetch when nobody answers (Phase 13.4)', () => {
  afterEach(() => { vi.unstubAllEnvs(); vi.restoreAllMocks(); });

  it('outside the home build the message stays what the browser said', async () => {
    global.fetch = vi.fn(() => Promise.reject(new TypeError('Failed to fetch')));
    await expect(apiFetch('/api/months')).rejects.toMatchObject({ unreachable: true, message: 'Failed to fetch' });
  });

  it('a connection lost halfway through the answer counts as not reached', async () => {
    global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.reject(new TypeError('network lost')) }));
    await expect(apiFetch('/api/months')).rejects.toMatchObject({ unreachable: true });
  });

  describe('a Mac that never answers, in the home build', () => {
    const outcome = (asked) => { const seen = {}; asked.catch((err) => { seen.err = err; }); return seen; };
    beforeEach(() => {
      vi.stubEnv('VITE_HOME', '1');
      vi.useFakeTimers();
      global.fetch = vi.fn((_, { signal } = {}) => new Promise((_ok, reject) => {
        signal?.addEventListener('abort', () => reject(new DOMException('stopped', 'AbortError')));
      }));
    });
    afterEach(() => vi.useRealTimers());

    it.each([
      ['signing in', () => login('owner', 'invented')],
      ['changing an entry', () => changeEntry('a', {})],
      ['deleting one', () => deleteEntry('a', 0)],
      ['any other save', () => apiFetch('/api/budgets', { method: 'PUT', body: {} })],
    ])('%s says so within fifteen seconds', async (_, ask) => {
      const seen = outcome(ask());
      await vi.advanceTimersByTimeAsync(15000);
      expect(seen.err).toMatchObject({ unreachable: true, message: "Can't reach your Mac. Is it awake?" });
    });

    it('a question to the AI gets longer, not forever', async () => {
      const seen = outcome(askQuery('how much on coffee?'));
      await vi.advanceTimersByTimeAsync(30000);
      expect(seen.err).toBeUndefined();
      await vi.advanceTimersByTimeAsync(60000);
      expect(seen.err).toMatchObject({ unreachable: true });
    });
  });

  it('in the home build a server that failed says so in words', async () => {
    vi.stubEnv('VITE_HOME', '1');
    global.fetch = vi.fn(() => Promise.resolve({ ok: false, status: 500, statusText: '', json: () => Promise.resolve({ status: 500, error: 'x' }) }));
    await expect(apiFetch('/api/months')).rejects.toMatchObject({ status: 500, message: 'Something went wrong on your Mac.' });
  });

  it('giving up on purpose stays an AbortError, with a time limit too', async () => {
    global.fetch = vi.fn((_, { signal }) => new Promise((_ok, reject) => {
      signal.addEventListener('abort', () => reject(new DOMException('stopped', 'AbortError')));
    }));
    const ctrl = new AbortController();
    const asked = expect(apiFetch('/api/months', { signal: ctrl.signal, timeoutMs: 5000 })).rejects.toMatchObject({ name: 'AbortError' });
    ctrl.abort();
    await asked;
  });
});
