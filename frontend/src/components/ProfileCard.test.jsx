import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import ProfileCard from './ProfileCard.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const PROFILE = { birthYear: 1994, savingsTargetPct: 20, liquidSavings: null, version: 0 };

describe('ProfileCard', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('the demo shows it, with nothing to edit', async () => {
    global.fetch = routeFetch({ '/api/profile': PROFILE, '/api/salary': { salary: 100000, since: '2025-03' } });
    render(<PrivacyProvider><ProfileCard readOnly /></PrivacyProvider>);
    const card = await screen.findByRole('region', { name: 'Your profile' });
    expect([...card.querySelectorAll('dl > div')].map((d) => d.textContent)).toEqual(['Birth year1994', 'Savings target20% of your salary', 'Liquid savingsNot set']);
    expect(screen.queryByRole('button')).toBeNull();
  });

  it('values first; Cancel leaves them as they were, Save closes the form', async () => {
    global.fetch = routeFetch({ '/api/profile': PROFILE, 'PATCH /api/profile': { ...PROFILE, savingsTargetPct: 25, version: 1 }, '/api/salary': { salary: 100000, since: '2025-03' } });
    const onSaved = vi.fn();
    render(<PrivacyProvider><ProfileCard onSaved={onSaved} /></PrivacyProvider>);
    const edit = async () => fireEvent.click(await screen.findByRole('button', { name: 'Edit your profile' }));
    const typed = (v) => fireEvent.change(screen.getByLabelText('Savings target (%)'), { target: { value: v } });

    await edit();
    typed('50');
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.getByText('20% of your salary')).toBeTruthy();
    expect(onSaved).not.toHaveBeenCalled();

    await edit();
    expect(screen.getByLabelText('Savings target (%)').value).toBe('20');
    typed('25');
    fireEvent.click(screen.getByRole('button', { name: 'Save profile' }));
    expect(await screen.findByText('25% of your salary')).toBeTruthy();
    expect(screen.getByText('Saved.')).toBeTruthy();
    expect(onSaved).toHaveBeenCalled();
  });

  it('until something is set, opens as the form', async () => {
    global.fetch = routeFetch({ '/api/profile': { ...PROFILE, birthYear: null }, '/api/salary': { salary: null } });
    render(<PrivacyProvider><ProfileCard /></PrivacyProvider>);
    expect((await screen.findByLabelText('Birth year')).value).toBe('');
  });

  it('masks the salary line when salary is hidden', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/profile': PROFILE, '/api/salary': { salary: 100000, since: '2025-03' } });
    render(<PrivacyProvider><ProfileCard readOnly={false} /></PrivacyProvider>);
    fireEvent.click(await screen.findByRole('button', { name: 'Edit your profile' }));
    await waitFor(() => expect(screen.getByText(/Salary:/).textContent).toMatch(/₹ ••••••/));
    expect(screen.queryByText(/1,00,000/)).toBeNull();
  });
});
