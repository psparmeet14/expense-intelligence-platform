import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import BudgetVsActual from './BudgetVsActual.jsx';
import MonthPicker from './MonthPicker.jsx';
import CategoryAverages from './CategoryAverages.jsx';
import SalaryCard from './SalaryCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

/**
 * Phase 13.1 guard: the Overview speaks plain language. Internal terms (view numbers,
 * "projected", "partial", "trailing", "caps", "extrapolated", "median") must not reach the
 * screen. Renders each Overview component with invented data and scans its visible text and
 * hover text (title attributes).
 */
const RETIRED = /\bview [123]\b|\bproj\b|projected|partial|trailing|\bcaps\b|extrapolat|median/i;

const now = new Date();
const CUR = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
const before = new Date(now.getFullYear(), now.getMonth(), 0);   // last day of the previous month
const PREV_DAY = `${before.getFullYear()}-${String(before.getMonth() + 1).padStart(2, '0')}-${String(before.getDate()).padStart(2, '0')}`;

/** What the user can read: the text plus every hover title. */
const onScreen = (container) => container.textContent + ' '
  + [...container.querySelectorAll('[title]')].map((e) => e.getAttribute('title')).join(' ');

const item = (over) => ({
  category: 'Eat Out/Order', budget: 8000, actual: 2100, delta: 5900, pctUsed: 26.3, goalType: 'cap',
  status: 'UNDER', projectedActual: 9300, projectedPctUsed: 116.3, projectedStatus: 'OVER', ...over,
});
const BVA = {
  month: CUR, currency: 'INR', partialMonth: true, daysElapsed: 5, daysInMonth: 31,
  lastEntry: `${CUR}-05`, behindDays: 8, behind: true,
  items: [item(), item({ category: 'Groceries', projectedStatus: 'UNDER', projectedActual: 3500 }),
    item({ category: 'Investment', goalType: 'target', status: 'SHORT', projectedStatus: 'MET', delta: -5000 })],
};

describe('plain language on the Overview', () => {
  afterEach(() => vi.restoreAllMocks());

  it('budget bars, current month', () => {
    const { container } = render(<BudgetVsActual month={CUR} data={BVA} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/Spending vs budget/);
    expect(container.textContent).toMatch(/Heading over · ₹9,300/);
    expect(container.textContent).toMatch(/On track · heading for ₹3,500/);
    expect(container.textContent).toMatch(/so far \(to 5 [A-Z][a-z]{2}\)/);
  });

  it('budget bars, past month', () => {
    const { container } = render(<BudgetVsActual month="2026-05" data={{ ...BVA, month: '2026-05', partialMonth: false, behind: false }} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/₹5,900 under/);
  });

  it('budget bars, current month with no everyday spending recorded yet', () => {
    const data = { ...BVA, daysElapsed: 0, lastEntry: PREV_DAY, behindDays: 3,
      items: [item({ actual: 0, projectedActual: 0, projectedStatus: 'UNDER' })] };
    const { container } = render(<BudgetVsActual month={CUR} data={data} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/no everyday spending recorded yet/);
    expect(container.textContent).not.toMatch(/so far \(to/);          // no date from last month
    expect(container.textContent).toMatch(/Nothing yet/);
    expect(container.textContent).not.toMatch(/heading for ₹0/);
  });

  it('month picker', () => {
    const { container } = render(<MonthPicker months={['2026-05', CUR]} value={CUR} onChange={() => {}} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/IN PROGRESS/);
  });

  it('category averages', () => {
    const data = {
      window12: { from: '2025-07', to: '2026-06', months: 12 }, windowAll: { from: '2025-03', to: '2026-06', months: 16 },
      excludedPartialMonth: '2026-07',
      categories: [{ category: 'Transport', avg12: 5000, median12: 4800, avgAll: 3000, budget: 7000, avg12VsBudgetPct: -28.6, activeMonths12: 12 },
        { category: 'Miscellaneous', avg12: 12000, median12: 6000, avgAll: 12800, budget: 10000, avg12VsBudgetPct: 20.0, activeMonths12: 12 }],
      investment: null,
    };
    const { container } = render(<CategoryAverages data={data} />);
    expect(container.textContent).toMatch(/spiky/);                       // its hover text is scanned too
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('salary card, current month while behind', async () => {
    global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({
      month: CUR, current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000, left: 35500,
      kept: 55500, keptPct: 55.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31, committed: 0, committedItems: [], spendable: 35500,
      perDay: 1365.38, typicalMonth: 19000, projectedLeft: 19564.52, lastEntry: `${CUR}-05`, behindDays: 8, behind: true,
    }) }));
    const { container } = render(<PrivacyProvider><SalaryCard month={CUR} /></PrivacyProvider>);
    await screen.findByText(/As of 5/);
    expect(onScreen(container)).not.toMatch(RETIRED);
  });
});
