import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import SalaryCard from './SalaryCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

// The spec's invented example: ₹41,000 flexible, ₹12,400 everyday spent, ₹28,600 left for 26 days.
const CURRENT = {
  month: '2026-12', current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000,
  left: 35500, kept: 55500, keptPct: 55.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31,
  commitmentsSet: true, commitments: 52000, commitmentItems: [], setAsides: 7000, setAsideItems: [],
  paidFromSetAsides: 0, paidFromItems: [], flexible: 41000, everydaySpent: 12400, flexibleLeft: 28600,
  perDay: 1100, typicalMonth: 25000, projectedLeft: 7632.26,
};

function mockMonth(body) {
  global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) }));
}

const renderCard = (props = {}) => render(<PrivacyProvider><SalaryCard month="2026-12" {...props} /></PrivacyProvider>);

describe('SalaryCard', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('current month: flexible money left, per day, how it adds up, and the month-end forecast', async () => {
    mockMonth(CURRENT);
    renderCard();

    expect(await screen.findByText('Dec 2026 salary')).toBeTruthy();
    expect(screen.getByText('₹1,00,000')).toBeTruthy();
    expect(screen.getByText(/Left ₹35,500/)).toBeTruthy();
    expect(screen.getByText(/₹28,600 to spend · 26 days to go → about ₹1,100 a day/)).toBeTruthy();
    expect(screen.getByText(/Flexible money ₹41,000/).textContent)
      .toBe('Flexible money ₹41,000: salary − commitments ₹52,000 − set-asides ₹7,000. Everyday spending so far ₹12,400.');
    expect(screen.getByText(/end Dec with about/).textContent).toMatch(/₹7,632 of flexible money left/);
    expect(screen.queryByText(/set aside for what usually comes/)).toBeNull();   // 13.2's hold-back is gone
    expect(String(global.fetch.mock.calls[0][0])).toContain('/api/salary/month?month=2026-12');
  });

  it('says when the month is heading short', async () => {
    mockMonth({ ...CURRENT, projectedLeft: -2500 });
    renderCard();
    expect((await screen.findByText(/usual pace/)).textContent).toMatch(/end Dec about ₹2,500 short/);
  });

  it('shows the flexible money left the server sends, without re-deriving it', async () => {
    mockMonth({ ...CURRENT, flexibleLeft: 30500, perDay: 1173.08 });
    renderCard();

    expect(await screen.findByText(/₹30,500 to spend · 26 days to go → about ₹1,173 a day/)).toBeTruthy();
  });

  it('overspent: nothing left, and by how much', async () => {
    mockMonth({ ...CURRENT, flexibleLeft: -16400, perDay: -630.77 });
    renderCard();
    expect(await screen.findByText(/Nothing left to spend — ₹16,400 over/)).toBeTruthy();
  });

  it('until commitments are set, it asks for them instead of a figure', async () => {
    mockMonth({ ...CURRENT, commitmentsSet: false, flexible: null, everydaySpent: null, flexibleLeft: null, perDay: null, projectedLeft: null });
    renderCard();
    expect(await screen.findByText(/Set your monthly commitments on Plan/)).toBeTruthy();
    expect(screen.queryByText(/a day/)).toBeNull();
  });

  it('says what this month paid from a set-aside', async () => {
    mockMonth({ ...CURRENT, paidFromSetAsides: 32000, paidFromItems: [{ id: 3, name: 'Phone', amount: 32000 }] });
    renderCard();
    expect(await screen.findByText('Spent ₹44,500, ₹32,000 of it paid from your Phone set-aside.')).toBeTruthy();
  });

  it('behind: the figures are labelled as of the last entry, spread over the days after it', async () => {
    mockMonth({ ...CURRENT, behind: true, lastEntry: '2026-12-06', behindDays: 3, daysLeft: 25, perDay: 1144 });
    renderCard();

    expect(await screen.findByText(/As of 6 Dec: ₹28,600 to spend over 25 days → about ₹1,144 a day/)).toBeTruthy();
  });

  it('behind, nothing this month yet: no "as of" a day in the previous month — the whole month is left', async () => {
    mockMonth({ ...CURRENT, behind: true, lastEntry: '2026-11-28', behindDays: 5, daysLeft: 31, perDay: 922.58 });
    renderCard();

    const line = await screen.findByText(/₹28,600 to spend over 31 days → about ₹923 a day/);
    expect(line.textContent).not.toMatch(/As of/);
  });

  const PAST = { ...CURRENT, month: '2026-11', current: false, daysLeft: null, daysInMonth: null, commitmentsSet: null,
                 commitments: null, setAsides: null, flexible: null, everydaySpent: null, flexibleLeft: null, perDay: null,
                 typicalMonth: null, projectedLeft: null };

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

  it('past month: a big purchase paid from set-asides says how much of the spending came from them', async () => {
    mockMonth({ ...PAST, spent: 98000, invested: 15000, left: -13000, kept: 2000, keptPct: 2,
                paidFromSetAsides: 66000, paidFromItems: [{ id: 3, name: 'Phone', amount: 60000 }, { id: 5, name: 'Festivals & gifts', amount: 6000 }] });
    renderCard({ month: '2026-11' });

    expect(await screen.findByText('Spent ₹98,000, ₹66,000 of it paid from set-asides (Phone ₹60,000 · Festivals & gifts ₹6,000).')).toBeTruthy();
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
    expect(screen.queryByText(/35,500|28,600|41,000/)).toBeNull();
    expect(screen.queryByRole('img')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Show' }));
    expect(await screen.findByText('₹1,00,000')).toBeTruthy();
    expect(window.localStorage.getItem('eip.salaryHidden')).toBe('0');
  });
});
