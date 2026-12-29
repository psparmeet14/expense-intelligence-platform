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
const edit = async () => fireEvent.click(await screen.findByRole('button', { name: 'Edit monthly salary' }));
const renderSettings = (props = {}) => render(<PrivacyProvider><SalarySettings {...props} /></PrivacyProvider>);

describe('SalarySettings', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('a change applies from this month unless "all months" is ticked', async () => {
    mockSalary();
    const onSaved = vi.fn();
    renderSettings({ onSaved });

    expect(await screen.findByText('₹1,00,000')).toBeTruthy();             // the value first
    expect(screen.getByText(/since Mar 2025/)).toBeTruthy();
    await edit();
    const input = screen.getByLabelText('Monthly salary');
    expect(input.value).toBe('100000');
    fireEvent.change(input, { target: { value: '110000' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save salary' }));

    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(putBody()).toEqual({ salary: 110000, allMonths: false });
    expect(screen.getByText('Saved — applies from Dec 2026.')).toBeTruthy();
    expect(screen.getByText('₹1,10,000')).toBeTruthy();
    expect(screen.queryByRole('spinbutton')).toBeNull();          // Save closes the form
  });

  it('Cancel leaves it as it was', async () => {
    mockSalary();
    renderSettings();
    await edit();
    fireEvent.change(screen.getByLabelText('Monthly salary'), { target: { value: '5' } });
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.getByText('₹1,00,000')).toBeTruthy();
    await edit();
    expect(screen.getByLabelText('Monthly salary').value).toBe('100000');
    expect(global.fetch.mock.calls.some(([, o]) => o?.method === 'PUT')).toBe(false);
  });

  it('until it is set, opens as the form', async () => {
    mockSalary({ ...SET, salary: null, since: null });
    renderSettings();
    expect((await screen.findByLabelText('Monthly salary')).value).toBe('');
    expect(screen.queryByRole('button', { name: 'Cancel' })).toBeNull();
  });

  it('"all months" is sent when ticked', async () => {
    mockSalary();
    renderSettings();
    await edit();
    fireEvent.click(screen.getByLabelText(/Use for all months/));
    fireEvent.click(screen.getByRole('button', { name: 'Save salary' }));

    await waitFor(() => expect(putBody()).toEqual({ salary: 100000, allMonths: true }));
  });

  it('hidden: the value never reaches the page, and saving is off', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    mockSalary();
    const { container } = renderSettings();

    expect(await screen.findByText('₹ ••••••')).toBeTruthy();
    expect(container.outerHTML).not.toMatch(/1,00,000|100000/);
    await edit();
    expect(screen.getByRole('button', { name: 'Show to edit' })).toBeTruthy();
    expect(screen.queryByRole('spinbutton')).toBeNull();
    expect(screen.queryByText(/1,00,000|100000/)).toBeNull();
    expect(screen.getByRole('button', { name: 'Save salary' }).disabled).toBe(true);
  });

  it('the demo shows it, with nothing to edit, set or not', async () => {
    mockSalary();
    const { unmount } = renderSettings({ readOnly: true });
    expect(await screen.findByText('₹1,00,000')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    unmount();

    mockSalary({ ...SET, salary: null, since: null });
    renderSettings({ readOnly: true });
    expect(await screen.findByText('Not set')).toBeTruthy();
    expect(screen.queryByRole('spinbutton')).toBeNull();
  });
});
