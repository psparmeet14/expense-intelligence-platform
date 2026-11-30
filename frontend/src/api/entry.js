import { apiFetch } from './http.js';

/** Create a transaction (Phase 3). Returns the created row on 201; throws with `.status` on 4xx. */
export function createTransaction(body) {
  return apiFetch('/api/transactions', { method: 'POST', body });
}

/**
 * Live categorization suggestion. Read-only. `signal` lets the caller enforce the ~800ms
 * budget; any failure/timeout is the caller's cue to degrade to manual (never surfaced).
 * Returns { suggestions: [{category, subcategory, confidence}], source, preselect }.
 */
export function suggestCategory(description, signal) {
  return apiFetch('/api/categorization/suggest', { method: 'POST', body: { description }, signal });
}
