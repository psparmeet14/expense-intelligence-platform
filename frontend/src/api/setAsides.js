import { apiFetch } from './http.js';

/**
 * Set-asides (Phase 13.3): money put aside each month for a big purchase or a yearly bill. GET is
 * demo-readable; every write is owner-only (403 for demo). Each write returns the whole list, with
 * balances worked out by the server.
 */
export const getSetAsides = () => apiFetch('/api/set-asides');

/** `{ name, monthlyAmount, target | null }`; an amount change applies from the current month. */
export const createSetAside = (draft) => apiFetch('/api/set-asides', { method: 'POST', body: draft });
export const changeSetAside = (id, draft) => apiFetch(`/api/set-asides/${id}`, { method: 'PUT', body: draft });

/** Stops the monthly amount from this month; it stays listed until its balance is spent. */
export const closeSetAside = (id) => apiFetch(`/api/set-asides/${id}/close`, { method: 'POST' });

/** Marks an expense as paid from a set-aside, or (null) back to this month's spending. */
export const payFrom = (txnId, setAsideId) =>
  apiFetch(`/api/transactions/${txnId}/set-aside`, { method: 'PATCH', body: { setAsideId } });
