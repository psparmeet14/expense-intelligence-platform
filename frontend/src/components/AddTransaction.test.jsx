import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import AddTransaction from './AddTransaction.jsx';

const TAXONOMY = { Bills: ['Insurance', 'Subscriptions', 'Other'], Rent: [], Transport: ['Fuel', 'Ride-hailing', 'Other'] };

beforeEach(() => {
  // taxonomy loads; suggest returns nothing (no description typed, so it won't fire anyway)
  global.fetch = vi.fn((url) => {
    if (String(url).includes('/api/taxonomy')) {
      return Promise.resolve({ ok: true, json: () => Promise.resolve(TAXONOMY) });
    }
    return Promise.resolve({ ok: true, json: () => Promise.resolve({ suggestions: [], source: null, preselect: false }) });
  });
});

afterEach(() => { vi.restoreAllMocks(); });

describe('AddTransaction', () => {
  test('submit is disabled until amount > 0 and a category is chosen', async () => {
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());

    expect(screen.getByRole('button', { name: /add transaction/i }).disabled).toBe(true);

    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '240' } });
    expect(screen.getByRole('button', { name: /add transaction/i }).disabled).toBe(true); // no category yet

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    expect(screen.getByRole('button', { name: /add transaction/i }).disabled).toBe(false);
  });

  test('category options come from the taxonomy (all 3 keys)', async () => {
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Bills' })).toBeTruthy());

    const options = [...screen.getByLabelText('Category').querySelectorAll('option')]
      .map((o) => o.textContent);
    expect(options).toContain('Bills');
    expect(options).toContain('Rent');
    expect(options).toContain('Transport');
  });

  test('subcategory dropdown follows the chosen category (childless Rent shows none)', async () => {
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    // Transport's children are offered
    expect(screen.getByRole('option', { name: 'Ride-hailing' })).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Rent' } });
    // Rent has no children → no subcategory <select> rendered
    expect(screen.queryByRole('option', { name: 'Ride-hailing' })).toBeNull();
  });

  test('a manual submit posts suggestionSource=null and fires onCreated (dashboard refresh)', async () => {
    const onCreated = vi.fn();
    render(<AddTransaction onCreated={onCreated} />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());

    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '131' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));

    await waitFor(() => expect(onCreated).toHaveBeenCalledTimes(1));
    // the create hit the POST endpoint, and a manual choice carries no suggestion origin
    const createCall = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
    expect(createCall[1].method).toBe('POST');
    expect(JSON.parse(createCall[1].body).suggestionSource).toBeNull();
  });

  test('accepting a rule preselect posts suggestionSource=RULE (origin preserved, not collapsed to LLM)', async () => {
    // suggest returns a deterministic RULE hit that pre-selects the category
    global.fetch = vi.fn((url) => {
      const u = String(url);
      if (u.includes('/api/taxonomy')) return Promise.resolve({ ok: true, json: () => Promise.resolve(TAXONOMY) });
      if (u.includes('/api/categorization/suggest')) {
        return Promise.resolve({ ok: true, json: () => Promise.resolve({
          suggestions: [{ category: 'Transport', subcategory: 'Ride-hailing', confidence: 1 }],
          source: 'RULE', preselect: true,
        }) });
      }
      return Promise.resolve({ ok: true, json: () => Promise.resolve({ id: 'x', version: 0 }) });
    });

    const { container } = render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());

    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '240' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'lunch at office' } });

    // after the 600ms debounce, the rule hit pre-selects Transport (read by id — the
    // label gains a "· suggested" span, so getByLabelText('Category') no longer matches)
    await waitFor(() => expect(container.querySelector('#category').value).toBe('Transport'), { timeout: 2500 });

    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));

    await waitFor(() => {
      const createCall = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(createCall).toBeTruthy();
      expect(JSON.parse(createCall[1].body).suggestionSource).toBe('RULE');
    });
  });

  // --- Phase 5 fast-follow: entry-time split proposal ---

  function fetchWithSplit(items) {
    return vi.fn((url) => {
      const u = String(url);
      if (u.includes('/api/taxonomy')) return Promise.resolve({ ok: true, json: () => Promise.resolve(TAXONOMY) });
      if (u.includes('/api/split/suggest')) return Promise.resolve({ ok: true, json: () => Promise.resolve({ items }) });
      if (u.includes('/api/categorization/suggest')) return Promise.resolve({ ok: true, json: () => Promise.resolve({ suggestions: [], source: null, preselect: false }) });
      return Promise.resolve({ ok: true, json: () => Promise.resolve({ id: 'x', version: 0 }) });
    });
  }

  async function fillMultiItem() {
    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '60' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'lunch (30) + tea (30)' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
  }

  test('a BALANCED split proposal shows the banner and the submit posts items', async () => {
    global.fetch = fetchWithSplit([
      { label: 'lunch', amount: 30, subcategory: null },
      { label: 'tea', amount: 30, subcategory: null },
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(screen.getByLabelText('Save as itemized split')).toBeTruthy(), { timeout: 2500 });
    expect(screen.getByText(/Save as itemized split \(2 items\)/)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));
    await waitFor(() => {
      const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(JSON.parse(call[1].body).items).toEqual([
        { label: 'lunch', amount: 30, subcategory: null },
        { label: 'tea', amount: 30, subcategory: null },
      ]);
    });
  });

  test('unchecking the split toggle drops the items from the submit', async () => {
    global.fetch = fetchWithSplit([
      { label: 'lunch', amount: 30, subcategory: null },
      { label: 'tea', amount: 30, subcategory: null },
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(screen.getByLabelText('Save as itemized split')).toBeTruthy(), { timeout: 2500 });
    fireEvent.click(screen.getByLabelText('Save as itemized split'));   // opt out
    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));

    await waitFor(() => {
      const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(call).toBeTruthy();
      expect(JSON.parse(call[1].body).items).toBeUndefined();
    });
  });

  test('an UNBALANCED proposal is never offered or submitted', async () => {
    global.fetch = fetchWithSplit([
      { label: 'lunch', amount: 30, subcategory: null },
      { label: 'tea', amount: 20, subcategory: null },   // 50 ≠ 60
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(global.fetch.mock.calls.some(([u]) => String(u).includes('/api/split/suggest'))).toBe(true), { timeout: 2500 });
    expect(screen.queryByLabelText('Save as itemized split')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));
    await waitFor(() => {
      const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(JSON.parse(call[1].body).items).toBeUndefined();
    });
  });

  test('Pay from: once a set-aside exists, an expense can draw on it (Phase 13.3)', async () => {
    const SET_ASIDES = { month: '2026-12', items: [{ id: 3, name: 'Phone', monthlyAmount: 4000, balance: 36000 }] };
    global.fetch = vi.fn((url, opts) => {
      const u = String(url);
      const ok = (b) => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(b) });
      if (u.includes('/api/taxonomy')) return ok(TAXONOMY);
      if (u.includes('/api/set-asides')) return ok(SET_ASIDES);
      if (u.includes('/api/transactions') && opts?.method === 'POST') return ok({});
      return ok({ suggestions: [], source: null, preselect: false });
    });
    const onCreated = vi.fn();
    render(<AddTransaction onCreated={onCreated} />);

    const payFrom = await screen.findByLabelText('Pay from');
    expect(payFrom.value).toBe('');                                         // this month's money by default
    expect(screen.getByRole('option', { name: 'Phone set-aside (₹36,000 in it)' })).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Type'), { target: { value: 'income' } });
    expect(screen.queryByLabelText('Pay from')).toBeNull();                 // expenses only
    fireEvent.change(screen.getByLabelText('Type'), { target: { value: 'expense' } });

    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '32500' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Bills' } });
    fireEvent.change(screen.getByLabelText('Pay from'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: /add transaction/i }));

    await waitFor(() => expect(onCreated).toHaveBeenCalledWith('Added ₹32,500 · Bills · from Phone'));
    const create = global.fetch.mock.calls.find(([u, o]) => String(u).includes('/api/transactions') && o?.method === 'POST');
    expect(JSON.parse(create[1].body).setAsideId).toBe(3);
    expect(screen.getByLabelText('Pay from').value).toBe('');                // reset for the next entry
  });

  test('just after midnight in India the form is on the new day, and it can be saved', async () => {
    const zone = process.env.TZ;
    process.env.TZ = 'Asia/Kolkata';
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-27T20:30:00Z') });   // 2 am on the 28th in India
    try {
      render(<AddTransaction />);
      await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
      expect(screen.getByLabelText('Date').value).toBe('2026-12-28');
      expect(screen.getByLabelText('Date').max).toBe('2026-12-28');
    } finally {
      vi.useRealTimers();
      if (zone === undefined) delete process.env.TZ; else process.env.TZ = zone;
    }
  });

  test('Pay from stays hidden until a set-aside exists', async () => {
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    expect(screen.queryByLabelText('Pay from')).toBeNull();
  });
});
