import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Budgets from './Budgets.jsx';

const SETTINGS = {
  month: '2026-12',
  currency: 'INR',
  items: [
    { category: 'Eat Out/Order', goalType: 'cap', budget: 10000.0, since: '2025-03', typical: 6240.0, suggested: 7000.0 },
    { category: 'Investment', goalType: 'target', budget: 25000.0, since: '2025-03', typical: 15000.0, suggested: null },
    { category: 'Bills', goalType: 'cap', budget: 5000.0, since: '2025-03', typical: 430.0, suggested: 500.0 },
    { category: 'Utilities', goalType: 'cap', budget: null, since: null, typical: null, suggested: null },
    { category: 'Rent', goalType: 'cap', budget: null, since: null, typical: 12000.0, suggested: 12000.0 },
  ],
};

// GET and PUT share a path, so route on method + path.
function mockFetch(putResponse = SETTINGS) {
  return vi.fn((url, opts) => {
    const path = String(url).replace('http://localhost:8080', '');
    const method = opts?.method || 'GET';
    const ok = (body) => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
    if (method === 'PUT' && path === '/api/budgets') {
      if (putResponse.status) {
        return Promise.resolve({ ok: false, status: putResponse.status, statusText: 'err',
          json: () => Promise.resolve({ detail: putResponse.detail }) });
      }
      return ok(putResponse);
    }
    if (path === '/api/budgets') return ok(SETTINGS);
    return ok({});
  });
}

const putCall = () => global.fetch.mock.calls.find(([, o]) => o?.method === 'PUT');

describe('Budgets', () => {
  afterEach(() => vi.restoreAllMocks());

  it('shows each category with its budget, a blank for none, and the target badge', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);

    expect((await screen.findByLabelText(/Eat Out\/Order/)).value).toBe('10000');
    expect(screen.getByLabelText(/Utilities/).value).toBe('');
    expect(screen.getByText('target')).toBeTruthy();
    expect(screen.getByText(/apply from/i).textContent).toMatch(/Dec 2026/);
    expect(screen.getByText(/Typical month ₹6,240/)).toBeTruthy();
  });

  it("Fill with my typical copies the server's suggestion into each existing spending budget — target and empty boxes stay", async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await screen.findByLabelText(/Eat Out\/Order/);

    fireEvent.click(screen.getByRole('button', { name: 'Fill with my typical' }));

    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('7000');   // the server's figure, not re-derived here
    expect(screen.getByLabelText(/Bills/).value).toBe('500');
    expect(screen.getByLabelText(/Investment/).value).toBe('25000');   // a target, not a cap
    expect(screen.getByLabelText(/Utilities/).value).toBe('');         // no history
    expect(screen.getByLabelText(/Rent/).value).toBe('');              // no budget by choice — not created
    expect(screen.getByRole('button', { name: /^save/i }).textContent).toBe('Save 2 changes');
    expect(putCall()).toBeUndefined();                                   // nothing saved yet

    fireEvent.click(screen.getByRole('button', { name: /reset/i }));
    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('10000');
  });

  it('flags a spending budget set below the typical month', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Eat Out\/Order/), { target: { value: '5000' } });

    expect(screen.getByText(/below your typical month/)).toBeTruthy();
  });

  it('sends only the changed rows, a cleared box as null, and refreshes the app', async () => {
    global.fetch = mockFetch();
    const onSaved = vi.fn();
    render(<Budgets onSaved={onSaved} />);
    const save = () => screen.getByRole('button', { name: /^save/i });

    await screen.findByLabelText(/Eat Out\/Order/);
    expect(save().disabled).toBe(true);   // nothing changed yet

    fireEvent.change(screen.getByLabelText(/Eat Out\/Order/), { target: { value: '12000' } });
    fireEvent.change(screen.getByLabelText(/Bills/), { target: { value: '' } });
    expect(save().textContent).toBe('Save 2 changes');
    fireEvent.click(save());

    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(JSON.parse(putCall()[1].body)).toEqual({ budgets: [
      { category: 'Eat Out/Order', budget: 12000 },
      { category: 'Bills', budget: null },
    ] });
    expect(screen.getByText(/Saved — applies from Dec 2026/)).toBeTruthy();
  });

  it('blocks saving a zero or negative budget', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Bills/), { target: { value: '0' } });

    expect(screen.getByText(/Must be more than ₹0/)).toBeTruthy();
    expect(screen.getByRole('button', { name: /^save/i }).disabled).toBe(true);
  });

  it('Reset restores the saved values', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    const eatOut = await screen.findByLabelText(/Eat Out\/Order/);
    fireEvent.change(eatOut, { target: { value: '9999' } });
    fireEvent.click(screen.getByRole('button', { name: /reset/i }));

    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('10000');
  });

  it('is read-only for the demo', async () => {
    global.fetch = mockFetch();
    render(<Budgets readOnly />);

    expect((await screen.findByLabelText(/Eat Out\/Order/)).disabled).toBe(true);
    expect(screen.getByRole('button', { name: /^save/i }).disabled).toBe(true);
    expect(screen.getByText(/Demo is read-only/)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Fill with my typical' })).toBeNull();
  });

  it("shows the server's message when a save is rejected", async () => {
    global.fetch = mockFetch({ status: 422, detail: 'Bills: at most 2 decimal places' });
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Bills/), { target: { value: '10.5' } });
    fireEvent.click(screen.getByRole('button', { name: /^save/i }));

    await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/2 decimal places/));
  });
});
