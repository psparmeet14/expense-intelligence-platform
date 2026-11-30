import { apiFetch } from './http.js';

/**
 * Entry-time split suggestion (Phase 5 fast-follow). Read-only: proposes the items the
 * description states. Returns { items: [{label, amount, subcategory}] } (empty when the row
 * isn't multi-item or no LLM is wired). The caller checks the exact-sum gate against its amount.
 */
export function suggestSplit(description, category, signal) {
  return apiFetch('/api/split/suggest', { method: 'POST', body: { description, category }, signal });
}

/**
 * PATCH a split-review decision (Phase 5). CONFIRM sends the edited items — the server
 * enforces the zero-balance rule (items must sum to the row amount EXACTLY); the UI's
 * remaining-balance chip mirrors it, never replaces it. REJECT sends no items and is sticky.
 * Throws with `.status` (409 = stale/state conflict, 422 = off-balance or bad values).
 */
export function reviewSplit(id, { action, version, items }) {
  return apiFetch(`/api/transactions/${id}/split`, {
    method: 'PATCH',
    body: { action, version, items },
  });
}
