import { describe, expect, test } from 'vitest';
import { render, screen } from '@testing-library/react';
import CategoryAverages from './CategoryAverages.jsx';

const data = {
  window12: { from: '2025-07', to: '2026-06', months: 12 },
  windowAll: { from: '2025-03', to: '2026-06', months: 16 },
  excludedPartialMonth: '2026-07',
  categories: [
    // spiky: |12000-6000|/6000 = 1.0 > 0.25; drift steady (12000 vs 12800 = -6%)
    { category: 'Miscellaneous', avg12: 12000, median12: 6000, avgAll: 12800, budget: 10000, avg12VsBudgetPct: 20.0, activeMonths12: 12 },
    // drift up: 5000 vs 3000 = +67%; under budget → negative pct
    { category: 'Transport', avg12: 5000, median12: 4800, avgAll: 3000, budget: 7000, avg12VsBudgetPct: -28.6, activeMonths12: 12 },
    // sparse: 2 active months ≤ 3; unbudgeted → vs-budget shows —
    { category: 'Health/Fitness', avg12: 800, median12: 800, avgAll: 800, budget: null, avg12VsBudgetPct: null, activeMonths12: 2 },
  ],
  investment: { category: 'Investment', avg12: 24000, median12: 23000, avgAll: 23000, budget: 23000, avg12VsBudgetPct: 4.3, activeMonths12: 12 },
};

describe('CategoryAverages', () => {
  test('states both windows and the excluded partial month', () => {
    render(<CategoryAverages data={data} />);
    expect(screen.getByText(/From your last 12 full months · all-time: 16 months/)).toBeTruthy();
    expect(screen.getByText(/Jul 2026 not counted yet/)).toBeTruthy();
  });

  test('flags spiky (mean≫median) and sparse (few active months), and — for unbudgeted', () => {
    render(<CategoryAverages data={data} />);
    expect(screen.getByText('spiky')).toBeTruthy();     // Miscellaneous only
    expect(screen.getByText('sparse')).toBeTruthy();    // Health/Fitness only
    expect(screen.getByText('—')).toBeTruthy();         // unbudgeted vs-budget cell
  });

  test('shows an upward drift arrow when avg12 exceeds all-time by >10%', () => {
    render(<CategoryAverages data={data} />);
    expect(screen.getByText('↑')).toBeTruthy();         // Transport (5000 vs 3000)
    expect(screen.queryByText('↓')).toBeNull();
  });

  test('separates Investment with its own labelled row', () => {
    render(<CategoryAverages data={data} />);
    expect(screen.getByText(/target to raise/i)).toBeTruthy();
    expect(screen.getByText('Investment')).toBeTruthy();
  });

  test('renders nothing when there are no complete months', () => {
    const { container } = render(<CategoryAverages data={{ ...data, categories: [] }} />);
    expect(container.firstChild).toBeNull();
  });

  test("the middle-month column isn't called \"typical\" — that word means the Budgets page's figure", () => {
    render(<CategoryAverages data={data} />);
    expect(screen.getByText('Middle month')).toBeTruthy();
    expect(screen.queryByText('Typical month')).toBeNull();
  });
});
