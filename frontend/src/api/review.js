import { apiFetch } from './http.js';

/**
 * The two review decisions (Phase 13.4 part C). `entries` are the `{ id, version }` pairs that were
 * on screen. Both return `{ saved, left }`: `left` had changed meanwhile and stay as they are.
 */

/** These entries, all of one category, are this subcategory: checked by the owner. */
export const chooseForAll = (entries, subcategory) =>
  apiFetch('/api/review/choose', { method: 'POST', body: { entries, subcategory } });

/** Take these entries as the AI suggested them, unchecked. */
export const acceptSuggestions = (entries) => apiFetch('/api/review/accept', { method: 'POST', body: { entries } });
