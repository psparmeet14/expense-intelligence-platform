import { apiFetch } from './http.js';

/**
 * Plan's summary (Phase 13.3), demo-readable: salary − commitments − set-asides = flexible money,
 * what the plan keeps against the savings target, and whether the everyday budgets fit.
 */
export const getPlan = () => apiFetch('/api/plan');
