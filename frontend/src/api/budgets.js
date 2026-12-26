import { apiFetch } from './http.js';

/**
 * Budget settings (Phase 10). GET is demo-readable: every category's budget in effect this
 * month. PUT is owner-only (403 for demo): `{ budgets: [{ category, budget | null }] }` changes
 * only the listed categories, from the current month on; null removes a budget.
 *
 * Phase 13.3: `commitments: true` marks a save from Plan's monthly commitments, after which the
 * flexible-money figures appear.
 */
export const getBudgets = () => apiFetch('/api/budgets');

export const saveBudgets = (budgets, commitments = false) =>
  apiFetch('/api/budgets', { method: 'PUT', body: commitments ? { budgets, commitments: true } : { budgets } });
