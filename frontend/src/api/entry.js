import { apiFetch } from './http.js';
import { isHome, REACH_MS } from '../lib/home.js';

/**
 * An id for an entry before it's saved (Phase 13.4), so sending it twice adds it once. Browsers
 * offer randomUUID only on https or localhost; without one the server picks the id.
 */
export const newEntryId = () => globalThis.crypto?.randomUUID?.();

/** Create a transaction (Phase 3). Returns the created row on 201; throws with `.status` on 4xx. */
export function createTransaction(body) {
  return apiFetch('/api/transactions', { method: 'POST', body, ...(isHome() ? { timeoutMs: REACH_MS } : {}) });
}

/** One whole entry with its split items: `{ id, version, app, date, amount, …, items, setAsideId }`. */
export const getEntry = (id, signal) => apiFetch(`/api/transactions/${id}`, { signal });

/**
 * Change an entry made in the app: the whole form plus the `version` it read (409 when the entry
 * changed meanwhile). `items` left out keeps the split it has, `[]` removes it.
 */
export const changeEntry = (id, body) => apiFetch(`/api/transactions/${id}`, { method: 'PUT', body });

/** Delete an entry made in the app, for good. */
export const deleteEntry = (id, version) => apiFetch(`/api/transactions/${id}/delete`, { method: 'POST', body: { version } });

/** The subcategory of any entry, or of one item of its split. Returns the entry. */
export const chooseSubcategory = (id, { version, itemId = null, subcategory }) =>
  apiFetch(`/api/transactions/${id}/subcategory`, { method: 'PATCH', body: { version, itemId, subcategory } });

/** "Nothing since": everything up to today is logged. */
export const markCaughtUp = () => apiFetch('/api/entries/caught-up', { method: 'POST' });

/**
 * Live categorization suggestion. Read-only. `signal` lets the caller enforce the ~800ms
 * budget; any failure/timeout is the caller's cue to degrade to manual (never surfaced).
 * Returns { suggestions: [{category, subcategory, confidence}], source, preselect }.
 */
export function suggestCategory(description, signal) {
  return apiFetch('/api/categorization/suggest', { method: 'POST', body: { description }, signal });
}
