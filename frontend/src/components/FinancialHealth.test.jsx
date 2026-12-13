import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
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
});
