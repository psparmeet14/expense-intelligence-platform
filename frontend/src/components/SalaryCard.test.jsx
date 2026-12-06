import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import SalaryCard from './SalaryCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

const CURRENT = {
  month: '2026-12', current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000,
  left: 35500, leftPct: 35.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31,
  committed: 0, committedItems: [], perDay: 1365.38, typicalMonth: 19000, projectedLeft: 19564.52,
};

function mockMonth(body) {
  global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) }));
}

const renderCard = (props = {}) => render(<PrivacyProvider><SalaryCard month="2026-12" {...props} /></PrivacyProvider>);

describe('SalaryCard', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('current month: what is left, per day, and the month-end forecast', async () => {
    mockMonth(CURRENT);
    renderCard();

    expect(await screen.findByText('Dec 2026 salary')).toBeTruthy();
    expect(screen.getByText('₹1,00,000')).toBeTruthy();
    expect(screen.getByText(/Left ₹35,500/)).toBeTruthy();
    expect(screen.getByText(/₹35,500 to spend · 26 days to go → about ₹1,365 a day/)).toBeTruthy();
    expect(screen.getByText(/end Dec with about/).textContent).toMatch(/₹19,565 left/);
    expect(String(global.fetch.mock.calls[0][0])).toContain('/api/salary/month?month=2026-12');
  });

  it('holds back what usually comes later, and says when the month is heading short', async () => {
    mockMonth({ ...CURRENT, left: 77500, committed: 42000, perDay: 1365.38, projectedLeft: -2500,
      committedItems: [{ category: 'Rent', amount: 12000 }, { category: 'Investment', amount: 20000 }] });
    renderCard();

    expect(await screen.findByText(/₹42,000 set aside for what usually comes in later: Rent ₹12,000 · Investment ₹20,000/)).toBeTruthy();
    expect(screen.getByText(/₹35,500 to spend/)).toBeTruthy();   // left − committed
    expect(screen.getByText(/usual pace/).textContent).toMatch(/end Dec about ₹2,500 short/);
  });

  it('past month: what was saved against the savings target', async () => {
    mockMonth({ ...CURRENT, month: '2026-11', current: false, left: 21000, leftPct: 17.5, daysLeft: null, perDay: null, projectedLeft: null });
    renderCard({ month: '2026-11' });

    expect(await screen.findByText('Saved ₹21,000')).toBeTruthy();
    expect(screen.getByText('(17.5% of salary)')).toBeTruthy();
    expect(screen.getByText('below your 20% target')).toBeTruthy();
  });

  it('no salary yet: invites setting one', async () => {
    mockMonth({ ...CURRENT, salary: null, left: null, leftPct: null });
    const onSetSalary = vi.fn();
    renderCard({ onSetSalary });

    fireEvent.click(await screen.findByRole('button', { name: 'Set salary' }));
    expect(onSetSalary).toHaveBeenCalled();
  });

  it('hidden: no salary figure or bar on screen, and Show brings them back (remembered)', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    mockMonth(CURRENT);
    renderCard();

    expect(await screen.findByText('Salary details hidden')).toBeTruthy();
    expect(screen.queryByText('₹1,00,000')).toBeNull();
    expect(screen.queryByText(/35,500/)).toBeNull();
    expect(screen.queryByRole('img')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Show' }));
    expect(await screen.findByText('₹1,00,000')).toBeTruthy();
    expect(window.localStorage.getItem('eip.salaryHidden')).toBe('0');
  });
});
