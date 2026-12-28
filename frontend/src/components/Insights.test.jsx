import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import Insights from './Insights.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { currentMonth } from '../lib/format.js';
import { routeFetch } from '../testing/routeFetch.js';

// All amounts invented.
const MONTH = currentMonth();
beforeEach(() => {
  window.localStorage.clear();
  globalThis.ResizeObserver ??= class { observe() {} unobserve() {} disconnect() {} };   // the trend chart sizes itself with it
});
afterEach(() => vi.restoreAllMocks());

it('the page in order: ask, the month, its salary, budgets, what to watch, where it went, then health, trend and averages (Phase 14)', async () => {
  global.fetch = routeFetch({
    '/api/salary/month': { month: MONTH, current: false, salary: 100000, spent: 42000, invested: 20000, left: 38000 },
    '/api/summary/budget-vs-actual': { month: MONTH, partialMonth: true, items: [] },
    '/api/advisor/insights': [], '/api/advisor/health': {},
    '/api/summary/by-category': { month: MONTH, totalSpent: 0, items: [] },
    '/api/summary/trend': { points: [{ month: MONTH, totalSpent: 42000, totalInvested: 20000 }] },
    '/api/summary/category-averages': { window12: { from: MONTH, to: MONTH, months: 1 }, windowAll: { from: MONTH, to: MONTH, months: 1 },
      categories: [{ category: 'Transport', avg12: 5000, median12: 4800, avgAll: 5000, budget: 7000, avg12VsBudgetPct: -28.6, activeMonths12: 12 }], investment: null },
  });
  const { container } = render(<PrivacyProvider><Insights months={[MONTH]} month={MONTH} onMonth={() => {}} /></PrivacyProvider>);
  await screen.findByText(/salary$/);
  await screen.findByText('What to watch');
  await screen.findByText('Financial health');
  const text = container.textContent;
  const at = ['Ask', 'Month in detail', 'salary', 'Spending vs budget', 'What to watch', 'Where it went', 'Financial health', 'Spending trend', 'What a normal month costs']
    .map((t) => [text.indexOf(t), t]);
  expect(at.filter(([i]) => i < 0)).toEqual([]);
  expect([...at].sort(([a], [b]) => a - b).map(([, t]) => t)).toEqual(at.map(([, t]) => t));
});
