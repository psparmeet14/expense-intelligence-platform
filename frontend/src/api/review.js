import { apiFetch } from './http.js';

/**
 * The one write call in the app (Task 3): PATCH a review decision.
 * Returns the updated row JSON on 200; throws an Error with `.status` set otherwise
 * (409 = stale/state conflict — re-fetch the queue; 422 = invalid values).
 */
export function reviewTransaction(id, { action, version, merchant, subcategory }) {
  return apiFetch(`/api/transactions/${id}/categorization`, {
    method: 'PATCH',
    body: { action, version, merchant, subcategory },
  });
}
