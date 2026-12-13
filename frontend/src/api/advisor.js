import { apiFetch } from './http.js';

/**
 * Phase 7 advisor calls — all read-only (the verdict is computed server-side in Java, so the
 * demo role can call them and they cost no tokens). The optional plain-language narration is a
 * separate askQuery() to /api/query.
 */
/** Phase 13.3: `setAsideId` (optional) pays from that set-aside; the rest is judged against this month's room. */
export const checkAffordability = (amount, category, setAsideId = null) =>
  apiFetch('/api/advisor/check', { method: 'POST', body: { amount, category: category || null, setAsideId: setAsideId || null } });

export const getHealth = () => apiFetch('/api/advisor/health');

export const getInsights = (month) =>
  apiFetch('/api/advisor/insights' + (month ? `?month=${month}` : ''));
