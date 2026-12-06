import { apiFetch } from './http.js';

/**
 * Salary (Phase 12). GETs are demo-readable; PUT is owner-only (403 for demo). A change applies
 * from the current month onward; `allMonths: true` replaces the whole history with one value.
 */
export const getSalary = () => apiFetch('/api/salary');

export const saveSalary = (salary, allMonths = false) =>
  apiFetch('/api/salary', { method: 'PUT', body: { salary, allMonths } });
