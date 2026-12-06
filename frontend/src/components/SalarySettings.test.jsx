import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import SalarySettings from './SalarySettings.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';

const SET = { month: '2026-12', currency: 'INR', salary: 100000, since: '2025-03' };

function mockSalary(get = SET, put = { ...SET, salary: 110000, since: '2026-12' }) {
  global.fetch = vi.fn((url, opts) => {
    const body = opts?.method === 'PUT' ? put : get;
    return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
  });
}

const putBody = () => JSON.parse(global.fetch.mock.calls.find(([, o]) => o?.method === 'PUT')[1].body);
const renderSettings = (props = {}) => render(<PrivacyProvider><SalarySettings {...props} /></PrivacyProvider>);

describe('SalarySettings', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('a change applies from this month unless "all months" is ticked', async () => {
    mockSalary();
    const onSaved = vi.fn();
    renderSettings({ onSaved });

    const input = await screen.findByLabelText('Monthly salary');
    expect(input.value).toBe('100000');
    expect(screen.getByText(/since Mar 2025/)).toBeTruthy();
    fireEvent.change(input, { target: { value: '110000' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save salary' }));

    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(putBody()).toEqual({ salary: 110000, allMonths: false });
    expect(screen.getByText('Saved — applies from Dec 2026.')).toBeTruthy();
  });

  it('"all months" is sent when ticked', async () => {
    mockSalary();
    renderSettings();
    fireEvent.click(await screen.findByLabelText(/Use for all months/));
    fireEvent.click(screen.getByRole('button', { name: 'Save salary' }));

    await waitFor(() => expect(putBody()).toEqual({ salary: 100000, allMonths: true }));
  });

  it('hidden: the value never reaches the page, and saving is off', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    mockSalary();
    renderSettings();

    expect(await screen.findByRole('button', { name: 'Show to edit' })).toBeTruthy();
    expect(screen.queryByLabelText('Monthly salary')).toBeNull();
    expect(screen.queryByText(/1,00,000|100000/)).toBeNull();
    expect(screen.getByRole('button', { name: 'Save salary' }).disabled).toBe(true);
  });

  it('demo is read-only', async () => {
    mockSalary();
    renderSettings({ readOnly: true });

    expect((await screen.findByLabelText('Monthly salary')).disabled).toBe(true);
    expect(screen.getByRole('button', { name: 'Save salary' }).disabled).toBe(true);
  });
});
