import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import FinancialHealth from './FinancialHealth.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const HEALTH = { savings: { profileComplete: true, actualSavingsRatePct: 55, windowMonths: 6, targetSavingsRatePct: 20, benchmarkRatePct: 20, emergencyFundMonths: 4.2 },
  spending: { essentialTotal: 62000, discretionaryTotal: 38000 } };

const renderHealth = () => render(<PrivacyProvider><FinancialHealth /></PrivacyProvider>);

describe('FinancialHealth', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('shows the savings rate from the server', async () => {
    global.fetch = routeFetch({ '/api/advisor/health': HEALTH });
    renderHealth();
    const rate = (await screen.findByText('Savings rate · last 6 months')).parentElement.textContent;
    expect(rate).toMatch(/55%/);
    expect(rate).toMatch(/investments count as kept · target 20%/);
  });

  it('a rate just under the target keeps its decimal, so it never reads as the target', async () => {
    global.fetch = routeFetch({ '/api/advisor/health': { ...HEALTH, savings: { ...HEALTH.savings, actualSavingsRatePct: 19.6 } } });
    renderHealth();
    const rate = (await screen.findByText('Savings rate · last 6 months')).parentElement.textContent;
    expect(rate).toMatch(/19\.6%/);
    expect(rate).not.toMatch(/^Savings rate · last 6 months20%/);
  });

  it('hides the savings rate with the salary', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/advisor/health': HEALTH });
    renderHealth();
    await screen.findByText('Financial health');
    expect(screen.getByText('•••')).toBeTruthy();
    expect(screen.getByText('hidden with your salary')).toBeTruthy();
  });

  describe('how these are worked out', () => {
    const FULL = {
      savings: { ...HEALTH.savings, incomeUsed: 95000, avgMonthlyExpense: 42750, essentialAvgMonthly: 21000 },
      spending: { from: '2026-06', to: '2026-11', essentialTotal: 126000, discretionaryTotal: 84000, byCategory: [
        { category: 'Rent', nature: 'essential', total: 102000 }, { category: 'Eat Out/Order', nature: 'discretionary', total: 72000 },
        { category: 'Home', nature: 'essential', total: 24000 }, { category: 'Home', nature: 'discretionary', total: 12000 }] },
    };
    const PROFILE = { birthYear: 1994, savingsTargetPct: 20, liquidSavings: 88200, version: 0 };
    const open = async (health = FULL, profile = PROFILE) => {
      global.fetch = routeFetch({ '/api/advisor/health': health, '/api/profile': profile });
      const { container } = renderHealth();
      fireEvent.click(await screen.findByRole('button', { name: 'How these are worked out' }));
      return () => container.querySelector('#health-explained')?.textContent;
    };

    it('opens and closes with the info button', async () => {
      const text = await open();
      const button = screen.getByRole('button', { name: 'How these are worked out' });
      expect(button.getAttribute('aria-expanded')).toBe('true');
      expect(text()).toContain('your last full months, Jun 2026 to Nov 2026');
      fireEvent.click(button);
      expect(button.getAttribute('aria-expanded')).toBe('false');
      expect(text()).toBeUndefined();
    });

    it('shows each sum with the figures it is made from', async () => {
      const text = await open();
      await screen.findByText(/88,200/);
      expect(text()).toContain('(₹95,000 salary − ₹42,750 spent) ÷ ₹95,000 = 55%');
      expect(text()).toContain('the average of the last 6 full months with a salary');
      expect(text()).toContain('₹88,200 liquid savings ÷ ₹21,000 a month = 4.2 months');
      expect(text()).toContain('Essential, 60%: Rent ₹1,02,000, Home ₹24,000');
      expect(text()).toContain('Discretionary, 40%: Eat Out/Order ₹72,000, Home ₹12,000');
      expect(text()).toContain('A category in both is divided by its subcategories.');
    });

    it('with the salary hidden, no figure gives it away', async () => {
      window.localStorage.setItem('eip.salaryHidden', '1');
      const text = await open();
      await screen.findByText(/88,200/);
      expect(text()).toContain('(₹ •••••• salary − ₹42,750 spent) ÷ ₹ •••••• = •••');
      expect(document.body.innerHTML).not.toMatch(/95,000|95000|55%/);
    });

    it("says what's missing when a figure can't be worked out", async () => {
      const text = await open({ savings: { profileComplete: false, targetSavingsRatePct: 20, essentialAvgMonthly: 0 },
        spending: { from: null, to: null, essentialTotal: 0, discretionaryTotal: 0, byCategory: [] } }, { ...PROFILE, liquidSavings: null });
      expect(text()).toContain('There are none yet');
      expect(text()).toContain('It needs your salary, set on Plan.');
      expect(text()).toContain('It needs your salary and your liquid savings, both set on Plan.');
      expect(text()).not.toMatch(/NaN|undefined|null|₹/);
    });

    it('before any full month has a salary, says what it compares instead', async () => {
      const text = await open({ ...FULL, savings: { ...FULL.savings, windowMonths: null } });
      expect(text()).toContain("your income now against an average month's spending");
    });
  });
});
