import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import WhatToWatch from './WhatToWatch.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const INSIGHTS = [
  { type: 'BUDGET_BREACH', severity: 'alert', title: 'Eat Out/Order is heading over its ₹9,500 budget' },
  { type: 'SAVINGS_GAP', severity: 'warn', title: 'Over the last 6 months you kept 14.5% of your salary' },
];

describe('WhatToWatch', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it("lists the picked month's insights in the server's order", async () => {
    global.fetch = routeFetch({ '/api/advisor/insights?month=2026-11': INSIGHTS });
    render(<PrivacyProvider><WhatToWatch month="2026-11" /></PrivacyProvider>);

    const first = await screen.findByText(/heading over/);
    const second = screen.getByText(/you kept 14.5%/);
    expect(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('hides the savings item with the salary', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/advisor/insights': INSIGHTS });
    render(<PrivacyProvider><WhatToWatch /></PrivacyProvider>);

    expect(await screen.findByText('Hidden with your salary')).toBeTruthy();
    expect(screen.queryByText(/14.5%/)).toBeNull();
    expect(screen.getByText(/heading over/)).toBeTruthy();
  });
});
