import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import SetAsides from './SetAsides.jsx';
import { routeFetch } from '../testing/routeFetch.js';

// Invented figures.
const PHONE = { id: 3, name: 'Phone', monthlyAmount: 4000, target: 60000, since: '2026-04', closedFrom: null,
                saved: 36000, paid: 0, balance: 36000 };
const TRIP = { id: 4, name: 'Trip', monthlyAmount: 2500, target: null, since: '2026-01', closedFrom: '2026-11',
               saved: 25000, paid: 21000, balance: 4000 };
const LIST = { month: '2026-12', currency: 'INR', items: [PHONE, TRIP], monthlyTotal: 4000,
               suggestion: { monthly: 6500, months: 12 } };

const calls = (method) => global.fetch.mock.calls.filter(([, o]) => (o?.method || 'GET') === method);
const bodyOf = (call) => JSON.parse(call[1].body);

describe('SetAsides', () => {
  afterEach(() => vi.restoreAllMocks());

  it('shows each set-aside with its amount, what is in it, its target, and the suggestion', async () => {
    global.fetch = routeFetch({ '/api/set-asides': LIST });
    render(<SetAsides />);

    expect(await screen.findByText('Phone')).toBeTruthy();
    expect(screen.getByText(/₹4,000 a month since Apr 2026/)).toBeTruthy();
    expect(screen.getByText('₹36,000 of ₹60,000')).toBeTruthy();
    expect(screen.getByText(/Closed from Nov 2026/)).toBeTruthy();
    expect(screen.getByText(/₹21,000 paid from it/)).toBeTruthy();
    expect(screen.getByText(/Your big months added about/).textContent)
      .toMatch(/about ₹6,500 a month over the last year/);
    expect(screen.queryByRole('button', { name: 'Change Trip' })).toBeNull();   // closed: nothing to change
  });

  it('says how many months the suggestion covers when it is under a year', async () => {
    global.fetch = routeFetch({ '/api/set-asides': { ...LIST, suggestion: { monthly: 3000, months: 8 } } });
    render(<SetAsides />);
    expect((await screen.findByText(/Your big months added about/)).textContent).toMatch(/over the last 8 months/);
  });

  it('adds one and refreshes the plan', async () => {
    const added = { ...LIST, items: [...LIST.items, { ...PHONE, id: 5, name: 'Festivals & gifts', monthlyAmount: 3000,
                                                      target: null, since: '2026-12', saved: 3000, balance: 3000 }] };
    global.fetch = routeFetch({ '/api/set-asides': LIST, 'POST /api/set-asides': added });
    const onSaved = vi.fn();
    render(<SetAsides onSaved={onSaved} />);

    fireEvent.click(await screen.findByRole('button', { name: 'Add a set-aside' }));
    const form = screen.getByRole('form', { name: 'New set-aside' });
    expect(within(form).getByRole('button', { name: 'Add' }).disabled).toBe(true);
    fireEvent.change(within(form).getByLabelText('Name'), { target: { value: ' Festivals & gifts ' } });
    fireEvent.change(within(form).getByLabelText('Each month'), { target: { value: '3000' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Add' }));

    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(bodyOf(calls('POST')[0])).toEqual({ name: 'Festivals & gifts', monthlyAmount: 3000, target: null });
    expect(screen.getByText('Festivals & gifts')).toBeTruthy();
    expect(screen.getByText('Added Festivals & gifts.')).toBeTruthy();
  });

  it('changes the amount from this month', async () => {
    global.fetch = routeFetch({ '/api/set-asides': LIST, 'PUT /api/set-asides/3': LIST });
    render(<SetAsides />);

    fireEvent.click(await screen.findByRole('button', { name: 'Change Phone' }));
    const form = screen.getByRole('form', { name: 'Change set-aside' });
    expect(within(form).getByLabelText('Target (optional)').value).toBe('60000');
    fireEvent.change(within(form).getByLabelText('Each month'), { target: { value: '5000' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Save' }));

    await waitFor(() => expect(calls('PUT')).toHaveLength(1));
    expect(bodyOf(calls('PUT')[0])).toEqual({ name: 'Phone', monthlyAmount: 5000, target: 60000 });
    expect(await screen.findByText('Saved — applies from Dec 2026.')).toBeTruthy();
  });

  it('closes one only after asking', async () => {
    global.fetch = routeFetch({ '/api/set-asides': LIST, 'POST /api/set-asides/3/close': LIST });
    render(<SetAsides />);

    fireEvent.click(await screen.findByRole('button', { name: 'Close Phone' }));
    expect(calls('POST')).toHaveLength(0);
    expect(screen.getByText(/Stop setting money aside for Phone from Dec 2026\?/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Close it' }));

    await waitFor(() => expect(calls('POST')).toHaveLength(1));
    expect(calls('POST')[0][0]).toMatch(/\/api\/set-asides\/3\/close$/);
  });

  it("shows the server's message, such as a name already used", async () => {
    global.fetch = routeFetch({ '/api/set-asides': LIST,
                                'POST /api/set-asides': { status: 409, detail: "a set-aside named 'phone' already exists" } });
    render(<SetAsides />);
    fireEvent.click(await screen.findByRole('button', { name: 'Add a set-aside' }));
    const form = screen.getByRole('form', { name: 'New set-aside' });
    fireEvent.change(within(form).getByLabelText('Name'), { target: { value: 'phone' } });
    fireEvent.change(within(form).getByLabelText('Each month'), { target: { value: '1000' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Add' }));

    expect((await screen.findByRole('alert')).textContent).toMatch(/already exists/);
  });

  it('is read-only for the demo', async () => {
    global.fetch = routeFetch({ '/api/set-asides': LIST });
    render(<SetAsides readOnly />);

    expect(await screen.findByText('Phone')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Add a set-aside' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Change Phone' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Close Phone' })).toBeNull();
    expect(screen.getByText('Demo is read-only.')).toBeTruthy();
  });
});
