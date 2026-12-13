import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Budgets from './Budgets.jsx';

const SETTINGS = {
  month: '2026-12',
  currency: 'INR',
  commitmentsSet: true,
  items: [
    { category: 'Eat Out/Order', goalType: 'cap', budget: 10000.0, since: '2025-03', typical: 6240.0, suggested: 7000.0, commitment: false },
    { category: 'Shopping & Salon', goalType: 'cap', budget: 12000.0, since: '2025-03', typical: 9100.0, suggested: 9500.0, commitment: false },
    { category: 'Groceries', goalType: 'cap', budget: null, since: null, typical: 4100.0, suggested: 4500.0, commitment: false },
    { category: 'Investment', goalType: 'target', budget: 25000.0, since: '2025-03', typical: 15000.0, suggested: null, commitment: true },
    { category: 'Bills', goalType: 'cap', budget: 5000.0, since: '2025-03', typical: 430.0, suggested: 500.0, commitment: true },
    { category: 'Utilities', goalType: 'cap', budget: null, since: null, typical: null, suggested: null, commitment: true },
    { category: 'Rent', goalType: 'cap', budget: null, since: null, typical: 12000.0, suggested: 12000.0, commitment: true },
  ],
};

// GET and PUT share a path, so route on method + path.
function mockFetch(putResponse = SETTINGS, settings = SETTINGS) {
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
    if (path === '/api/budgets') return ok(settings);
    return ok({});
  });
}

const putCall = () => global.fetch.mock.calls.find(([, o]) => o?.method === 'PUT');

describe('Budgets — everyday', () => {
  afterEach(() => vi.restoreAllMocks());

  it('lists only the everyday categories, with a blank for none', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);

    expect((await screen.findByLabelText(/Eat Out\/Order/)).value).toBe('10000');
    expect(screen.getByRole('heading', { name: 'Everyday budgets' })).toBeTruthy();
    expect(screen.getByLabelText(/Groceries/).value).toBe('');
    expect(screen.queryByLabelText(/Bills/)).toBeNull();          // a commitment, listed in the other card
    expect(screen.queryByLabelText(/Rent/)).toBeNull();
    expect(screen.getByText(/apply from/i).textContent).toMatch(/Dec 2026/);
    expect(screen.getByText(/Typical month ₹6,240/)).toBeTruthy();
  });

  it("Fill with my typical copies the server's suggestion into each existing spending budget — empty boxes stay", async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await screen.findByLabelText(/Eat Out\/Order/);

    fireEvent.click(screen.getByRole('button', { name: 'Fill with my typical' }));

    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('7000');   // the server's figure, not re-derived here
    expect(screen.getByLabelText(/Shopping/).value).toBe('9500');
    expect(screen.getByLabelText(/Groceries/).value).toBe('');         // no budget by choice — not created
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

    fireEvent.change(screen.getByLabelText(/Eat Out\/Order/), { target: { value: '12500' } });
    fireEvent.change(screen.getByLabelText(/Shopping/), { target: { value: '' } });
    expect(save().textContent).toBe('Save 2 changes');
    fireEvent.click(save());

    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(JSON.parse(putCall()[1].body)).toEqual({ budgets: [
      { category: 'Eat Out/Order', budget: 12500 },
      { category: 'Shopping & Salon', budget: null },
    ] });                                  // no commitments flag from the everyday card
    expect(screen.getByText(/Saved — applies from Dec 2026/)).toBeTruthy();
  });

  it('blocks saving a zero or negative budget', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Shopping/), { target: { value: '0' } });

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
    global.fetch = mockFetch({ status: 422, detail: 'Shopping & Salon: at most 2 decimal places' });
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Shopping/), { target: { value: '10.5' } });
    fireEvent.click(screen.getByRole('button', { name: /^save/i }));

    await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/2 decimal places/));
  });
});

describe('Budgets — monthly commitments', () => {
  afterEach(() => vi.restoreAllMocks());

  it('lists the fixed categories; Fill also fills an empty commitment, and the target stays', async () => {
    global.fetch = mockFetch();
    render(<Budgets kind="commitments" />);

    expect((await screen.findByLabelText(/Bills/)).value).toBe('5000');
    expect(screen.getByRole('heading', { name: 'Monthly commitments' })).toBeTruthy();
    expect(screen.queryByLabelText(/Eat Out/)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Fill with my typical' }));

    expect(screen.getByLabelText(/Rent/).value).toBe('12000');        // empty, but a commitment
    expect(screen.getByLabelText(/Bills/).value).toBe('500');
    expect(screen.getByLabelText(/Investment/).value).toBe('25000');  // a target: no suggestion
    expect(screen.getByLabelText(/Utilities/).value).toBe('');         // no history
  });

  it('saves the changed rows as commitments', async () => {
    global.fetch = mockFetch();
    render(<Budgets kind="commitments" />);
    fireEvent.change(await screen.findByLabelText(/Rent/), { target: { value: '11500' } });
    fireEvent.click(screen.getByRole('button', { name: /^save/i }));

    await waitFor(() => expect(putCall()).toBeTruthy());
    expect(JSON.parse(putCall()[1].body)).toEqual({
      budgets: [{ category: 'Rent', budget: 11500 }], commitments: true });
  });

  it('until they are set, asks for them and saves every row, even unchanged', async () => {
    global.fetch = mockFetch(SETTINGS, { ...SETTINGS, commitmentsSet: false });
    render(<Budgets kind="commitments" />);
    await screen.findByLabelText(/Bills/);

    expect(screen.getByText(/Check these and save, even if they're right/)).toBeTruthy();
    const save = screen.getByRole('button', { name: 'Save commitments' });
    expect(save.disabled).toBe(false);
    fireEvent.click(save);

    await waitFor(() => expect(putCall()).toBeTruthy());
    expect(JSON.parse(putCall()[1].body)).toEqual({ commitments: true, budgets: [
      { category: 'Investment', budget: 25000 },
      { category: 'Bills', budget: 5000 },
      { category: 'Utilities', budget: null },
      { category: 'Rent', budget: null },
    ] });
  });
});
