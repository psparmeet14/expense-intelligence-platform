import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';

/** home/sw.js, run with stand-ins for what the browser gives it. */
function load(files, stored) {
  const handlers = {};
  const cache = { addAll: vi.fn(() => Promise.resolve()), match: vi.fn((file) => Promise.resolve(stored[file])) };
  const caches = { open: vi.fn(() => Promise.resolve(cache)), keys: () => Promise.resolve(['eip-pages-old', 'eip-pages-v2', 'other']), delete: vi.fn() };
  const self = { location: { origin: 'https://home-mac.example.ts.net' }, addEventListener: (name, fn) => { handlers[name] = fn; },
    skipWaiting: vi.fn(), clients: { claim: vi.fn() } };
  const source = readFileSync('home/sw.js', 'utf8').replace('__VERSION__', 'v2').replace('__FILES__', JSON.stringify(files));
  const fetch = vi.fn(() => Promise.resolve('from the Mac'));
  new Function('self', 'caches', 'fetch', 'Request', source)(self, caches, fetch, class { constructor(url) { this.url = url; } });
  const ask = (path, { method = 'GET', mode = 'cors', origin = self.location.origin } = {}) => {
    const respondWith = vi.fn();
    handlers.fetch({ request: { url: origin + path, method, mode }, respondWith });
    return respondWith.mock.calls[0]?.[0];      // undefined: left to the browser, nothing stored
  };
  return { ask, caches, cache, fetch, handlers };
}

describe('opening without the Mac', () => {
  const files = ['/', '/assets/app.js', '/manifest.webmanifest'];

  it('serves its own pages from the phone', async () => {
    const { ask, fetch } = load(files, { '/': 'page', '/assets/app.js': 'script' });
    expect(await ask('/', { mode: 'navigate' })).toBe('page');
    expect(await ask('/index.html', { mode: 'navigate' })).toBe('page');
    expect(await ask('/assets/app.js')).toBe('script');
    expect(fetch).not.toHaveBeenCalled();
    expect(await ask('/manifest.webmanifest')).toBe('from the Mac');    // cleared by the phone: asked for again
  });

  it('never touches the figures, a write, or another site', () => {
    const { ask } = load(files, {});
    expect(ask('/api/salary/month')).toBeUndefined();
    expect(ask('/api/months', { mode: 'navigate' })).toBeUndefined();
    expect(ask('/api/transactions', { method: 'POST' })).toBeUndefined();
    expect(ask('/', { origin: 'https://fonts.example.com' })).toBeUndefined();
  });

  it('a new version replaces the old pages, and only those', async () => {
    const { handlers, caches } = load(files, {});
    let done;
    handlers.activate({ waitUntil: (p) => { done = p; } });
    await done;
    expect(caches.delete.mock.calls).toEqual([['eip-pages-old']]);
  });
});
