import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import BudgetVsActual from './BudgetVsActual.jsx';

// Invented figures; a complete month.
const item = (o) => ({ category: 'Eat Out/Order', budget: 9500, actual: 7200, delta: 2300, pctUsed: 75.8, goalType: 'cap',
  status: 'UNDER', projectedActual: 7200, projectedPctUsed: 75.8, projectedStatus: 'UNDER', commitment: false, ...o });
const DATA = { month: '2026-11', currency: 'INR', partialMonth: false, daysElapsed: 30, daysInMonth: 30, behind: false,
  items: [item(),
    item({ category: 'Utilities', budget: 2000, actual: 2600, delta: -600, status: 'OVER', projectedStatus: 'OVER', commitment: true }),
    item({ category: 'Investment', goalType: 'target', budget: 25000, actual: 25000, delta: 0, status: 'MET',
           projectedStatus: 'MET', commitment: true })] };

describe('BudgetVsActual', () => {
  it("labels a fixed category's bar as a commitment (Phase 13.3)", () => {
    render(<BudgetVsActual month="2026-11" data={DATA} onSelectRow={() => {}} />);

    expect(screen.getByText('commitment')).toBeTruthy();             // Utilities
    expect(screen.getByText('commitment · target')).toBeTruthy();    // Investment
    expect(screen.getAllByText(/commitment/)).toHaveLength(2);       // not Eat Out
  });

  it('says how much set-asides paid in a category, which its bar leaves out (Phase 13.3 review)', () => {
    const data = { ...DATA, items: [item({ category: 'Shopping & Salon', budget: 12000, actual: 3900, fromSetAsides: 17000 }),
      item({ fromSetAsides: 0 })] };
    render(<BudgetVsActual month="2026-11" data={data} onSelectRow={() => {}} />);

    expect(screen.getByText('₹17,000 paid from set-asides not counted')).toBeTruthy();
    expect(screen.getAllByText(/paid from set-asides/)).toHaveLength(1);   // not Eat Out
  });
});
