import { vi } from 'vitest';

/**
 * Test-only: the Mac's side of adding, reading and deleting entries, with the server's rule that one
 * id is one entry. `mode` is what goes wrong: 'asleep' (no connection), 'silent' (never answers),
 * 'down' (Tailscale's 502), 'lost' (it saves, but the reply is lost), or a status to refuse with; 401
 * also means that nobody is signed in. `refuse` refuses single entries: `{ id: status }`.
 */
export function fakeMac() {
  const mac = { entries: new Map(), deleted: new Set(), mode: null, refuse: {}, posts: 0 };
  const answer = (status, body) => Promise.resolve({ ok: status < 400, status, statusText: 'x', json: () => Promise.resolve(body) });
  mac.fetch = vi.fn((url, { method = 'GET', body, signal } = {}) => {
    if (mac.mode === 'asleep') return Promise.reject(new TypeError('Load failed'));
    if (mac.mode === 'silent') {
      return new Promise((_, reject) => { signal?.addEventListener('abort', () => reject(new DOMException('stopped', 'AbortError'))); });
    }
    if (mac.mode === 'down') return answer(502, {});
    if (String(url).endsWith('/api/auth/me')) return answer(200, { authenticated: mac.mode !== 401, loginRequired: true, demoLogin: false });
    if (mac.mode === 401) return answer(401, { detail: 'authentication required' });
    const [, id, action] = String(url).match(/\/api\/transactions(?:\/([^/]+))?(?:\/(\w+))?$/) ?? [];
    if (method === 'POST' && !id) {
      mac.posts += 1;
      const sent = JSON.parse(body);
      if (typeof mac.mode === 'number') return answer(mac.mode, { detail: `refused: ${mac.mode}` });
      if (mac.refuse[sent.id]) return answer(mac.refuse[sent.id], { detail: `refused: ${mac.refuse[sent.id]}` });
      if (mac.deleted.has(sent.id)) return answer(410, { detail: 'deleted since' });
      const had = mac.entries.get(sent.id);
      if (had && had.amount !== sent.amount) return answer(409, { detail: 'already saved, with other details' });
      if (!had) mac.entries.set(sent.id, { ...sent, version: 0 });
      return mac.mode === 'lost' ? Promise.reject(new TypeError('Load failed')) : answer(201, { id: sent.id, version: mac.entries.get(sent.id).version });
    }
    const entry = mac.entries.get(id);
    if (!entry) return answer(404, { detail: 'this entry is no longer there' });
    if (action === 'delete') { mac.entries.delete(id); mac.deleted.add(id); return answer(204); }
    return answer(200, entry);
  });
  return mac;
}
