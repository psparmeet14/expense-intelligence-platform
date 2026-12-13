import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import ProfileCard from './ProfileCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const PROFILE = { birthYear: 1994, savingsTargetPct: 20, liquidSavings: null, version: 0 };

describe('ProfileCard', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('is read-only for a demo user', async () => {
    global.fetch = routeFetch({ '/api/profile': PROFILE, '/api/salary': { salary: 100000, since: '2025-03' } });
    render(<PrivacyProvider><ProfileCard readOnly /></PrivacyProvider>);
    await screen.findByText('Your profile');
    expect(screen.getByText(/demo is read-only/i)).toBeTruthy();
    expect(screen.getByRole('button', { name: /save profile/i }).disabled).toBe(true);
  });

  it('masks the salary line when salary is hidden', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/profile': PROFILE, '/api/salary': { salary: 100000, since: '2025-03' } });
    render(<PrivacyProvider><ProfileCard readOnly={false} /></PrivacyProvider>);
    await waitFor(() => expect(screen.getByText(/Salary:/).textContent).toMatch(/₹ ••••••/));
    expect(screen.queryByText(/1,00,000/)).toBeNull();
  });
});
