import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import AffordCheck from './AffordCheck.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const TAXONOMY = { 'Shopping & Salon': ['Apparel'], Groceries: ['Supermarket'] };
const VERDICT = { band: 'COMFORTABLE', amount: 500, category: null, incomeUsed: 100000,
  savingsTargetMonthly: 20000, essentialAvgMonthly: 30000, discretionaryBudgetMonthly: 50000,
  discretionarySpentThisMonth: 5000, roomBefore: 45000, roomAfter: 44500, categoryBudget: null,
  categoryActual: null, categoryRoom: null, similarMonths: 0, similarTotal: 0, affordableNextMonth: false,
  note: 'Comfortable — this fits.' };

const renderCheck = () => render(<PrivacyProvider><AffordCheck /></PrivacyProvider>);

async function check(amount) {
  fireEvent.change(screen.getByLabelText(/amount/i), { target: { value: String(amount) } });
  fireEvent.click(screen.getByRole('button', { name: /^check$/i }));
  return screen.findByLabelText('verdict');
}

describe('AffordCheck', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('shows the verdict from the server band, with one line of why in place', async () => {
    // The server says POSTPONE; even if narration later said "yes", the chip must show Postpone.
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      'POST /api/advisor/check': { ...VERDICT, band: 'POSTPONE', amount: 60000, roomAfter: -15000 } });
    renderCheck();

    expect((await check(60000)).textContent).toBe('Postpone');
    expect(screen.getByText("₹15,000 more than this month's room")).toBeTruthy();
    expect(screen.queryByText(/Room left this month/)).toBeNull();   // the breakdown waits behind Why?
  });

  it('Why? opens the breakdown, the note and the explain button, and closes again', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, 'POST /api/advisor/check': VERDICT });
    renderCheck();
    await check(500);
    expect(screen.getByText('₹44,500 of room left this month after it')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    expect(screen.getByText(/Room left this month/)).toBeTruthy();
    expect(screen.getByText('Comfortable — this fits.')).toBeTruthy();
    expect(screen.getByRole('button', { name: /explain in words/i })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Hide why' }));
    expect(screen.queryByText(/Room left this month/)).toBeNull();
  });

  it('without a salary it says where to set one, and offers no breakdown', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      'POST /api/advisor/check': { ...VERDICT, band: 'PROFILE_INCOMPLETE' } });
    renderCheck();

    expect((await check(500)).textContent).toBe('Set your salary');
    expect(screen.getByText('Set your salary on Plan to get a verdict.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Why?' })).toBeNull();
  });

  it('masks salary-derived figures when salary is hidden, keeps spending figures', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, 'POST /api/advisor/check': VERDICT });
    renderCheck();
    await check(500);

    expect(screen.getByText(/of room left this month after it/).textContent).toBe('₹ •••••• of room left this month after it');
    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    expect(screen.queryByText('₹1,00,000')).toBeNull();                 // income line masked
    expect(screen.getByText('₹30,000')).toBeTruthy();                   // essentials aren't salary
    expect(screen.getByText('− Essentials, average month')).toBeTruthy(); // "typical" means one figure only
  });
});
