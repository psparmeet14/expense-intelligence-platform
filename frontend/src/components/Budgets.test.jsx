import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Budgets from './Budgets.jsx';

const SETTINGS = {
  month: '2026-12',
  currency: 'INR',
  commitmentsSet: true,
  commitmentsTotal: 31000.0,
  everydayTotal: 22000.0,
  items: [
    { category: 'Eat Out/Order', goalType: 'cap', budget: 10000.0, since: '2025-03', typical: 6240.0, suggested: 7000.0, commitment: false },
    { category: 'Shopping & Salon', goalType: 'cap', budget: 12000.0, since: '2025-03', typical: 9100.0, suggested: 9500.0, commitment: false },
    { category: 'Groceries', goalType: 'cap', budget: null, since: null, typical: 4100.0, suggested: 4500.0, commitment: false },
    { category: 'Investment', goalType: 'target', budget: 26000.0, since: '2025-03', typical: 15000.0, suggested: null, commitment: true },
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

/** The values show first; this opens the form. */
const edit = async (title = 'everyday budgets') => fireEvent.click(await screen.findByRole('button', { name: `Edit ${title}` }));
const COMMITMENTS = 'monthly commitments';
/** The list as read, a line at a time. */
const rows = (title) => [...screen.getByRole('region', { name: title }).querySelectorAll('dl > div')].map((d) => d.textContent);

const putCall = () => global.fetch.mock.calls.find(([, o]) => o?.method === 'PUT');

describe('Budgets — everyday', () => {
  afterEach(() => vi.restoreAllMocks());

  it('lists only the everyday categories, with a blank for none', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await edit();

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
    await edit();
    await screen.findByLabelText(/Eat Out\/Order/);

    fireEvent.click(screen.getByRole('button', { name: 'Fill with my typical' }));

    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('7000');   // the server's figure, not re-derived here
    expect(screen.getByLabelText(/Shopping/).value).toBe('9500');
    expect(screen.getByLabelText(/Groceries/).value).toBe('');         // no budget by choice — not created
    expect(screen.getByRole('button', { name: /^save/i }).textContent).toBe('Save 2 changes');
    expect(putCall()).toBeUndefined();                                   // nothing saved yet

    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(rows('Everyday budgets')[0]).toBe('Eat Out/Order₹10,000');
  });

  it('flags a spending budget set below the typical month', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await edit();
    fireEvent.change(await screen.findByLabelText(/Eat Out\/Order/), { target: { value: '5000' } });

    expect(screen.getByText(/below your typical month/)).toBeTruthy();
  });

  it('sends only the changed rows, a cleared box as null, and refreshes the app', async () => {
    global.fetch = mockFetch();
    const onSaved = vi.fn();
    render(<Budgets onSaved={onSaved} />);
    await edit();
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
    expect(screen.queryByRole('spinbutton')).toBeNull();                  // Save closes the form
  });

  it('blocks saving a zero or negative budget', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await edit();
    fireEvent.change(await screen.findByLabelText(/Shopping/), { target: { value: '0' } });

    expect(screen.getByText(/Must be more than ₹0/)).toBeTruthy();
    expect(screen.getByRole('button', { name: /^save/i }).disabled).toBe(true);
  });

  it('the values come first, with their total, and what is below a typical month', async () => {
    global.fetch = mockFetch(SETTINGS, { ...SETTINGS, items: SETTINGS.items.map((i) => (i.category === 'Shopping & Salon' ? { ...i, typical: 12800 } : i)) });
    render(<Budgets />);
    await screen.findByText('Total');
    expect(rows('Everyday budgets')).toEqual(['Eat Out/Order₹10,000', 'Shopping & Salonbelow your typical month, ₹12,800₹12,000', 'GroceriesNot set',
      'Total₹22,000']);                                                 // the server's total
    expect(screen.queryByRole('spinbutton')).toBeNull();
    expect(screen.queryByText(/apply from/i)).toBeNull();                 // the explanation waits in the form
  });

  it('Cancel leaves everything as it was, and saves nothing', async () => {
    global.fetch = mockFetch();
    render(<Budgets />);
    await edit();
    fireEvent.change(screen.getByLabelText(/Eat Out\/Order/), { target: { value: '9999' } });
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(rows('Everyday budgets')[0]).toBe('Eat Out/Order₹10,000');
    expect(putCall()).toBeUndefined();

    await edit();
    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('10000');
  });

  it('until there is one, opens as the form; Reset puts back what was there', async () => {
    global.fetch = mockFetch(SETTINGS, { ...SETTINGS, items: SETTINGS.items.map((i) => (i.commitment ? i : { ...i, budget: null, since: null })) });
    render(<Budgets />);
    fireEvent.change(await screen.findByLabelText(/Eat Out\/Order/), { target: { value: '9999' } });
    expect(screen.queryByRole('button', { name: 'Cancel' })).toBeNull();   // nothing to go back to
    fireEvent.click(screen.getByRole('button', { name: 'Reset' }));
    expect(screen.getByLabelText(/Eat Out\/Order/).value).toBe('');
  });

  it('the demo shows the values, with nothing to edit, set or not', async () => {
    global.fetch = mockFetch();
    const { unmount } = render(<Budgets readOnly />);
    expect(await screen.findByText('₹10,000')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    unmount();

    global.fetch = mockFetch(SETTINGS, { ...SETTINGS, commitmentsSet: false });
    render(<Budgets kind="commitments" readOnly />);
    expect(await screen.findByText('Rent')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    expect(screen.queryByRole('spinbutton')).toBeNull();
  });

  it("shows the server's message when a save is rejected", async () => {
    global.fetch = mockFetch({ status: 422, detail: 'Shopping & Salon: at most 2 decimal places' });
    render(<Budgets />);
    await edit();
    fireEvent.change(await screen.findByLabelText(/Shopping/), { target: { value: '10.5' } });
    fireEvent.click(screen.getByRole('button', { name: /^save/i }));

    await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/2 decimal places/));
    expect(screen.getByLabelText(/Shopping/).value).toBe('10.5');          // still open, as typed
  });
});

describe('Budgets — monthly commitments', () => {
  afterEach(() => vi.restoreAllMocks());

  it('lists the fixed categories; Fill also fills an empty commitment, and the target stays', async () => {
    global.fetch = mockFetch();
    render(<Budgets kind="commitments" />);
    await edit(COMMITMENTS);

    expect((await screen.findByLabelText(/Bills/)).value).toBe('5000');
    expect(screen.getByRole('heading', { name: 'Monthly commitments' })).toBeTruthy();
    expect(screen.queryByLabelText(/Eat Out/)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Fill with my typical' }));

    expect(screen.getByLabelText(/Rent/).value).toBe('12000');        // empty, but a commitment
    expect(screen.getByLabelText(/Bills/).value).toBe('500');
    expect(screen.getByLabelText(/Investment/).value).toBe('26000');  // a target: no suggestion
    expect(screen.getByLabelText(/Utilities/).value).toBe('');         // no history
  });

  it('saves the changed rows as commitments', async () => {
    global.fetch = mockFetch();
    render(<Budgets kind="commitments" />);
    await edit(COMMITMENTS);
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
      { category: 'Investment', budget: 26000 },
      { category: 'Bills', budget: 5000 },
      { category: 'Utilities', budget: null },
      { category: 'Rent', budget: null },
    ] });
  });
});
