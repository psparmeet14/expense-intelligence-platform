import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Advisor from './Advisor.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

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

const HEALTH = { savings: { profileComplete: true, actualSavingsRatePct: 55, windowMonths: 6, targetSavingsRatePct: 20, benchmarkRatePct: 20, emergencyFundMonths: 4.2 },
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
    const rate = (await screen.findByText('Savings rate · last 6 months')).parentElement.textContent;
    expect(rate).toMatch(/55%/);
    expect(rate).toMatch(/investments count as kept · target 20%/);
  });

  it('a rate just under the target keeps its decimal, so it never reads as the target', async () => {
    global.fetch = routeFetch({ '/api/advisor/health': { ...HEALTH, savings: { ...HEALTH.savings, actualSavingsRatePct: 19.6 } },
      '/api/advisor/insights': [], '/api/taxonomy': TAXONOMY, '/api/profile': PROFILE });
    render(<Advisor readOnly={false} />);
    const rate = (await screen.findByText('Savings rate · last 6 months')).parentElement.textContent;
    expect(rate).toMatch(/19\.6%/);
    expect(rate).not.toMatch(/^Savings rate · last 6 months20%/);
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

  it('masks salary-derived figures when salary is hidden, keeps spending figures', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({
      '/api/advisor/health': HEALTH,
      '/api/advisor/insights': [{ type: 'SAVINGS_GAP', severity: 'warn', title: "You're saving 12% vs your 20% goal" }],
      '/api/taxonomy': TAXONOMY,
      '/api/profile': PROFILE,
      '/api/salary': { month: '2026-12', salary: 100000, since: '2025-03' },
      'POST /api/advisor/check': { band: 'COMFORTABLE', amount: 500, category: null, incomeUsed: 100000,
        savingsTargetMonthly: 20000, essentialAvgMonthly: 30000, discretionaryBudgetMonthly: 50000,
        discretionarySpentThisMonth: 5000, roomBefore: 45000, roomAfter: 44500, categoryBudget: null,
        categoryActual: null, categoryRoom: null, similarMonths: 0, similarTotal: 0, affordableNextMonth: false,
        note: 'Comfortable.' },
    });
    render(<PrivacyProvider><Advisor readOnly={false} /></PrivacyProvider>);

    await screen.findByText('Financial health');
    expect(screen.getByText('•••')).toBeTruthy();                      // savings rate
    expect(screen.getByText('Hidden with your salary')).toBeTruthy();   // savings-gap insight
    expect(screen.queryByText(/12% vs your 20%/)).toBeNull();
    await waitFor(() => expect(screen.getByText(/Salary:/).textContent).toMatch(/₹ ••••••/));

    fireEvent.change(screen.getByLabelText(/amount/i), { target: { value: '500' } });
    fireEvent.click(screen.getByRole('button', { name: /check/i }));
    await screen.findByLabelText('verdict');
    expect(screen.queryByText('₹1,00,000')).toBeNull();                 // income line masked
    expect(screen.getByText('₹30,000')).toBeTruthy();                   // essentials aren't salary
    expect(screen.getByText('− Essentials, average month')).toBeTruthy(); // "typical" means one figure only
    window.localStorage.clear();
  });
});
