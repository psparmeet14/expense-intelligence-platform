import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import SalaryCard from './SalaryCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

const CURRENT = {
  month: '2026-12', current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000,
  left: 35500, kept: 55500, keptPct: 55.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31,
  committed: 0, committedItems: [], spendable: 35500, perDay: 1365.38, typicalMonth: 19000, projectedLeft: 19564.52,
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
    expect(screen.getByText(/₹35,500 to spend/)).toBeTruthy();   // the server's left − committed
    expect(screen.getByText(/usual pace/).textContent).toMatch(/end Dec about ₹2,500 short/);
  });

  it('shows the spendable amount the server sends, without re-deriving it', async () => {
    mockMonth({ ...CURRENT, spendable: 30000, perDay: 1153.85 });
    renderCard();

    expect(await screen.findByText(/₹30,000 to spend · 26 days to go → about ₹1,154 a day/)).toBeTruthy();
  });

  it('behind: the figures are labelled as of the last entry, spread over the days after it', async () => {
    mockMonth({ ...CURRENT, behind: true, lastEntry: '2026-12-06', behindDays: 3, daysLeft: 25, perDay: 1420 });
    renderCard();

    expect(await screen.findByText(/As of 6 Dec: ₹35,500 to spend over 25 days → about ₹1,420 a day/)).toBeTruthy();
  });

  it('behind, nothing this month yet: no "as of" a day in the previous month — the whole month is left', async () => {
    mockMonth({ ...CURRENT, behind: true, lastEntry: '2026-11-28', behindDays: 5, daysLeft: 31, perDay: 1145.16 });
    renderCard();

    const line = await screen.findByText(/₹35,500 to spend over 31 days → about ₹1,145 a day/);
    expect(line.textContent).not.toMatch(/As of/);
  });

  const PAST = { ...CURRENT, month: '2026-11', current: false, daysLeft: null, spendable: null, perDay: null, projectedLeft: null };

  it('past month: what was kept — invested plus unspent — against the savings target', async () => {
    mockMonth({ ...PAST, salary: 100000, spent: 62000, invested: 15000, left: 23000, kept: 38000, keptPct: 38 });
    renderCard({ month: '2026-11' });

    expect(await screen.findByText('Kept ₹38,000')).toBeTruthy();
    expect(screen.getByText('(38% of salary)')).toBeTruthy();
    expect(screen.getByText(': ₹15,000 invested + ₹23,000 unspent')).toBeTruthy();
    expect(screen.getByText('✓ met your 20% target')).toBeTruthy();
  });

  it('past month: invested more than was left — kept the difference, the rest from savings', async () => {
    mockMonth({ ...PAST, spent: 92000, invested: 15000, left: -7000, kept: 8000, keptPct: 8 });
    renderCard({ month: '2026-11' });

    expect(await screen.findByText('Kept ₹8,000')).toBeTruthy();
    expect(screen.getByText(': invested ₹15,000, ₹7,000 of it from earlier savings')).toBeTruthy();
    expect(screen.getByText('below your 20% target')).toBeTruthy();
  });

  it('past month: spent more than the salary', async () => {
    mockMonth({ ...PAST, spent: 105000, invested: 0, left: -5000, kept: -5000, keptPct: -5 });
    renderCard({ month: '2026-11' });

    expect(await screen.findByText('Spent ₹5,000 more than your salary')).toBeTruthy();
  });

  it('no salary yet: invites setting one', async () => {
    mockMonth({ ...CURRENT, salary: null, left: null, kept: null, keptPct: null });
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
