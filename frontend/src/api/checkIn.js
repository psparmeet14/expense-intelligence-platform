import { apiFetch } from './http.js';

/** Mark Home's card done (Phase 13.4 part D): `kind` 'week' or 'month', `start` its first day. Owner-only. */
export const markDone = (kind, start) => apiFetch('/api/check-in/done', { method: 'POST', body: { kind, start } });
