import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Advisor from './Advisor.jsx';

// Route each endpoint the component calls to a canned response.
function routeFetch(map) {
  return vi.fn((url, opts) => {
    const path = String(url).replace('http://localhost:8080', '');
    const entry = map[path] ?? map[`${opts?.method || 'GET'} ${path}`];
    if (!entry) return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({}) });
    if (entry.status && entry.status >= 400) {
      return Promise.resolve({ ok: false, status: entry.status, statusText: 'err',
        json: () => Promise.resolve({ detail: entry.detail || 'error' }) });
    }
    return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(entry.body ?? entry) });
  });
}

const HEALTH = { savings: { profileComplete: true, actualSavingsRatePct: 55, targetSavingsRatePct: 20, benchmarkRatePct: 20, emergencyFundMonths: 4.2 },
  spending: { essentialTotal: 60000, discretionaryTotal: 40000 } };
const PROFILE = { monthlyIncome: 100000, birthYear: 1994, savingsTargetPct: 20, liquidSavings: null, version: 0 };
const TAXONOMY = { 'Shopping & Salon': ['Apparel'], Groceries: ['Supermarket'] };

describe('Advisor', () => {
  afterEach(() => vi.restoreAllMocks());

  it('renders the verdict chip from the tool JSON band, not from prose', async () => {
    global.fetch = routeFetch({
      '/api/advisor/health': HEALTH,
      '/api/advisor/insights': [],
      '/api/taxonomy': TAXONOMY,
      '/api/profile': PROFILE,
      // The server says POSTPONE; even if narration later said "yes", the chip must show Postpone.
      'POST /api/advisor/check': { band: 'POSTPONE', amount: 60000, category: 'Shopping & Salon',
        incomeUsed: 100000, savingsTargetMonthly: 20000, essentialAvgMonthly: 30000,
        discretionaryBudgetMonthly: 50000, discretionarySpentThisMonth: 5000, roomBefore: 45000,
        roomAfter: -15000, categoryBudget: null, categoryActual: null, categoryRoom: null,
        similarMonths: 0, similarTotal: 0, affordableNextMonth: false, note: 'Hold off.' },
    });
    render(<Advisor readOnly={false} />);
    await screen.findByText('Financial health');

    fireEvent.change(screen.getByLabelText(/amount/i), { target: { value: '60000' } });
    fireEvent.click(screen.getByRole('button', { name: /check/i }));

    await waitFor(() => expect(screen.getByLabelText('verdict').textContent).toBe('Postpone'));
    expect(screen.getByText(/Room left this month/i)).toBeTruthy();
  });

  it('health header shows the savings rate from the server', async () => {
    global.fetch = routeFetch({ '/api/advisor/health': HEALTH, '/api/advisor/insights': [],
      '/api/taxonomy': TAXONOMY, '/api/profile': PROFILE });
    render(<Advisor readOnly={false} />);
    expect((await screen.findByText('Savings rate')).parentElement.textContent).toMatch(/55%/);
  });

  it('shows the read-only message and 403 path for a demo user', async () => {
    global.fetch = routeFetch({ '/api/advisor/health': HEALTH, '/api/advisor/insights': [],
      '/api/taxonomy': TAXONOMY, '/api/profile': PROFILE,
      'PATCH /api/profile': { status: 403, detail: 'insufficient permissions' } });
    render(<Advisor readOnly={true} />);
    await screen.findByText('Your profile');
    expect(screen.getByText(/demo is read-only/i)).toBeTruthy();
    expect(screen.getByRole('button', { name: /save profile/i }).disabled).toBe(true);
  });
});
