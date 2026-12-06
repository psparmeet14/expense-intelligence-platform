import { apiFetch } from './http.js';

/**
 * The transactions ledger (Phase 11): every line newest first, confirmed split entries item by
 * item. Read-only. Empty filters are left out of the query string.
 */
export function getLedger({ page = 0, size = 50, month, category, q } = {}, signal) {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  if (month) params.set('month', month);
  if (category) params.set('category', category);
  if (q) params.set('q', q);
  return apiFetch(`/api/ledger?${params}`, { signal });
}
