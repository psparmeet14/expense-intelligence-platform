import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import AddTransaction from './AddTransaction.jsx';
import { localDay } from '../lib/format.js';
import { routeFetch } from '../testing/routeFetch.js';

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

    expect(screen.getByRole('button', { name: 'Add' }).disabled).toBe(true);

    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '240' } });
    expect(screen.getByRole('button', { name: 'Add' }).disabled).toBe(true); // no category yet

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    expect(screen.getByRole('button', { name: 'Add' }).disabled).toBe(false);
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

    fireEvent.click(screen.getByRole('button', { name: /^More/ }));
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

    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '131' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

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

    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '240' } });
    fireEvent.change(screen.getByLabelText('What'), { target: { value: 'lunch at office' } });

    // after the 600ms debounce, the rule hit pre-selects Transport (read by id — the
    // label gains a "· filled in for you" span, so getByLabelText('Category') no longer matches)
    await waitFor(() => expect(container.querySelector('#category').value).toBe('Transport'), { timeout: 2500 });

    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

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
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '150' } });
    fireEvent.change(screen.getByLabelText('What'), { target: { value: 'filter coffee (37) + club sandwich (113)' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
  }

  test('a BALANCED split proposal shows the banner and the submit posts items', async () => {
    global.fetch = fetchWithSplit([
      { label: 'filter coffee', amount: 37, subcategory: null },
      { label: 'club sandwich', amount: 113, subcategory: null },
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(screen.getByLabelText(/Split into 2 items/)).toBeTruthy(), { timeout: 2500 });

    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    await waitFor(() => {
      const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(JSON.parse(call[1].body).items).toEqual([
        { label: 'filter coffee', amount: 37, subcategory: null },
        { label: 'club sandwich', amount: 113, subcategory: null },
      ]);
    });
  });

  test('unchecking the split toggle drops the items from the submit', async () => {
    global.fetch = fetchWithSplit([
      { label: 'filter coffee', amount: 37, subcategory: null },
      { label: 'club sandwich', amount: 113, subcategory: null },
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(screen.getByLabelText(/Split into 2 items/)).toBeTruthy(), { timeout: 2500 });
    fireEvent.click(screen.getByLabelText(/Split into 2 items/));   // opt out
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

    await waitFor(() => {
      const call = global.fetch.mock.calls.find(([u]) => String(u).includes('/api/transactions'));
      expect(call).toBeTruthy();
      expect(JSON.parse(call[1].body).items).toBeUndefined();
    });
  });

  test('an UNBALANCED proposal is never offered or submitted', async () => {
    global.fetch = fetchWithSplit([
      { label: 'filter coffee', amount: 37, subcategory: null },
      { label: 'club sandwich', amount: 100, subcategory: null },   // 137 ≠ 150
    ]);
    render(<AddTransaction />);
    await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
    await fillMultiItem();

    await waitFor(() => expect(global.fetch.mock.calls.some(([u]) => String(u).includes('/api/split/suggest'))).toBe(true), { timeout: 2500 });
    expect(screen.queryByLabelText(/Split into/)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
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

    fireEvent.click(screen.getByRole('button', { name: /^More/ }));
    const payFrom = await screen.findByLabelText('Pay from');
    expect(payFrom.value).toBe('');                                         // this month's money by default
    expect(screen.getByRole('option', { name: 'Phone set-aside (₹36,000 in it)' })).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Type'), { target: { value: 'income' } });
    expect(screen.queryByLabelText('Pay from')).toBeNull();                 // expenses only
    fireEvent.change(screen.getByLabelText('Type'), { target: { value: 'expense' } });

    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '32500' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Bills' } });
    fireEvent.change(screen.getByLabelText('Pay from'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

    await waitFor(() => expect(onCreated).toHaveBeenCalled());
    expect(onCreated.mock.calls[0][0].what).toBe('₹32,500 · Bills · from Phone');
    const create = global.fetch.mock.calls.find(([u, o]) => String(u).includes('/api/transactions') && o?.method === 'POST');
    expect(JSON.parse(create[1].body).setAsideId).toBe(3);
  });

  test('just after midnight in India the form is on the new day, and it can be saved', async () => {
    const zone = process.env.TZ;
    process.env.TZ = 'Asia/Kolkata';
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-27T20:30:00Z') });   // 2 am on the 28th in India
    try {
      render(<AddTransaction />);
      await waitFor(() => expect(screen.getByRole('option', { name: 'Transport' })).toBeTruthy());
      expect(screen.getByRole('button', { name: 'Today' }).getAttribute('aria-pressed')).toBe('true');
      fireEvent.click(screen.getByRole('button', { name: 'Another day' }));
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
    fireEvent.click(screen.getByRole('button', { name: /^More/ }));
    expect(screen.queryByLabelText('Pay from')).toBeNull();
  });
});

// Phase 13.4: the short form.
describe('quick add', () => {
  const USUALS = [
    { label: 'filter coffee', amount: 37, category: 'Eat Out/Order', subcategory: 'Cafe/Coffee' },
    { label: 'metro', amount: 35.5, category: 'Transport', subcategory: null },
  ];
  const TAX = { ...TAXONOMY, 'Eat Out/Order': ['Cafe/Coffee', 'Restaurant'] };
  const api = (over = {}) => routeFetch({
    '/api/taxonomy': TAX, '/api/entries/usuals': USUALS, '/api/set-asides': { items: [] },
    '/api/categorization/suggest': { suggestions: [], source: null, preselect: false },
    'POST /api/transactions': { id: 'saved-1', version: 0 }, ...over,
  });
  const posts = () => global.fetch.mock.calls.filter(([u, o]) => String(u).endsWith('/api/transactions') && o?.method === 'POST')
    .map(([, o]) => JSON.parse(o.body));
  const pressed = (name) => screen.getByRole('button', { name }).getAttribute('aria-pressed') === 'true';

  test('a usual fills the whole form: one more tap saves it', async () => {
    global.fetch = api();
    const onCreated = vi.fn();
    render(<AddTransaction onCreated={onCreated} />);

    fireEvent.click(await screen.findByRole('button', { name: 'Filter coffee ₹37' }));
    expect(screen.getByLabelText('Amount').value).toBe('37');
    expect(screen.getByLabelText('What').value).toBe('filter coffee');
    expect(screen.getByLabelText(/^Category/).value).toBe('Eat Out/Order');
    expect(screen.getByRole('button', { name: /^More/ }).textContent).toContain('Cafe/Coffee');   // never out of sight

    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith({ id: 'saved-1', version: 0, what: '₹37 · Eat Out/Order' }, false));
    expect(posts()[0]).toMatchObject({ date: localDay(), amount: 37, txnType: 'expense', category: 'Eat Out/Order',
      subcategory: 'Cafe/Coffee', description: 'filter coffee', suggestionSource: 'RULE', setAsideId: null });
    // the words are the usual's own, so nobody is asked what they mean
    expect(global.fetch.mock.calls.some(([u]) => String(u).includes('/suggest'))).toBe(false);
  });

  test('choosing Investment is enough: it is saved as an investment, not as spending', async () => {
    global.fetch = api({ '/api/taxonomy': { ...TAX, Investment: ['Mutual Funds/SIP', 'Other'] } });
    const onCreated = vi.fn();
    render(<AddTransaction onCreated={onCreated} />);
    await screen.findByRole('option', { name: 'Investment' });
    const choose = (category) => fireEvent.change(screen.getByLabelText('Category'), { target: { value: category } });
    const more = () => screen.getByRole('button', { name: /^More|^Less/ });

    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '12000' } });
    choose('Investment');
    expect(more().textContent).toContain('investment');    // said before saving, without opening More
    choose('Transport');
    expect(more().textContent).not.toContain('investment');
    choose('Investment');
    fireEvent.click(more());
    expect([...screen.getByLabelText('Type').options].map((o) => o.value)).toEqual(['investment', 'income', 'transfer']);

    fireEvent.click(screen.getByRole('button', { name: 'Add another' }));
    await waitFor(() => expect(posts()).toHaveLength(1));
    expect(posts()[0]).toMatchObject({ category: 'Investment', txnType: 'investment' });

    await waitFor(() => expect(screen.getByLabelText('Amount').value).toBe(''));
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '260' } });
    choose('Transport');
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(posts()).toHaveLength(2));
    expect(posts()[1]).toMatchObject({ category: 'Transport', txnType: 'expense' });
  });

  test('income and transfer stay as chosen when the category changes', async () => {
    global.fetch = api({ '/api/taxonomy': { ...TAX, Investment: ['Mutual Funds/SIP', 'Other'] } });
    render(<AddTransaction />);
    await screen.findByRole('option', { name: 'Investment' });
    fireEvent.click(screen.getByRole('button', { name: /^More/ }));
    fireEvent.change(screen.getByLabelText('Type'), { target: { value: 'income' } });
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Investment' } });
    expect(screen.getByLabelText('Type').value).toBe('income');
  });

  test('Add another clears the form, keeps the day, and gives the next entry its own id', async () => {
    global.fetch = api();
    const onCreated = vi.fn();
    render(<AddTransaction onCreated={onCreated} />);
    fireEvent.click(screen.getByRole('button', { name: 'Yesterday' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Metro ₹35.5' }));
    fireEvent.click(screen.getByRole('button', { name: 'Add another' }));

    await waitFor(() => expect(onCreated).toHaveBeenCalledWith(expect.objectContaining({ what: '₹35.5 · Transport' }), true));
    expect(screen.getByLabelText('Amount').value).toBe('');
    expect(screen.getByLabelText('What').value).toBe('');
    expect(screen.getByLabelText('Category').value).toBe('');
    expect(pressed('Yesterday')).toBe(true);
    expect(document.activeElement).toBe(screen.getByLabelText('Amount'));

    fireEvent.click(screen.getByRole('button', { name: 'Metro ₹35.5' }));
    fireEvent.click(screen.getByRole('button', { name: 'Add another' }));
    await waitFor(() => expect(posts()).toHaveLength(2));
    expect(posts().map((p) => p.date)).toEqual([localDay(1), localDay(1)]);
    expect(posts()[0].id).toMatch(/^[0-9a-f-]{36}$/);
    expect(posts()[1].id).not.toBe(posts()[0].id);
  });

  test('a retry after an error sends the same id, so it cannot be added twice', async () => {
    global.fetch = api({ 'POST /api/transactions': { status: 503, detail: 'try again' } });
    render(<AddTransaction />);
    fireEvent.click(await screen.findByRole('button', { name: 'Metro ₹35.5' }));
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    expect((await screen.findByRole('alert')).textContent).toBe('try again');
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

    await waitFor(() => expect(posts()).toHaveLength(2));
    expect(posts()[1].id).toBe(posts()[0].id);
    expect(screen.getByLabelText('Amount').value).toBe('35.5');   // still there to retry
  });

  test('on a phone the keypad waits for a tap; on desktop the cursor starts in Amount', async () => {
    global.fetch = api();
    const { unmount } = render(<AddTransaction mobile />);
    expect(document.activeElement).not.toBe(screen.getByLabelText('Amount'));
    unmount();
    render(<AddTransaction />);
    expect(document.activeElement).toBe(screen.getByLabelText('Amount'));
  });

  test('no usuals yet: no empty box', async () => {
    global.fetch = api({ '/api/entries/usuals': [] });
    render(<AddTransaction />);
    await screen.findByRole('option', { name: 'Transport' });
    expect(screen.queryByRole('group', { name: 'Your usuals' })).toBeNull();
  });
});

describe('changing an entry', () => {
  const TAX = { ...TAXONOMY, 'Eat Out/Order': ['Cafe/Coffee', 'Restaurant'] };
  const ENTRY = { id: 'e1', version: 4, app: true, date: '2026-11-20', amount: 150, txnType: 'expense', category: 'Eat Out/Order',
    subcategory: null, merchant: null, description: 'filter coffee (37) + club sandwich (113)', setAsideId: null, setAsideName: null,
    items: [{ id: 7, label: 'filter coffee', amount: 37, subcategory: null }, { id: 8, label: 'club sandwich', amount: 113, subcategory: null }] };
  const api = (over = {}) => routeFetch({
    '/api/taxonomy': TAX, '/api/set-asides': { items: [{ id: 3, name: 'Phone', balance: 36000 }] },
    '/api/entries/usuals': [{ label: 'metro', amount: 35, category: 'Transport', subcategory: null }],
    '/api/split/suggest': { items: [] }, '/api/categorization/suggest': { suggestions: [], source: null, preselect: false }, ...over,
  });
  const sent = (path) => global.fetch.mock.calls.filter(([u, o]) => String(u).endsWith(path) && o?.method && o.method !== 'GET')
    .map(([, o]) => ({ method: o.method, ...JSON.parse(o.body) }));

  test('opens with everything in it, and saving names the version it read', async () => {
    global.fetch = api();
    const onChanged = vi.fn();
    render(<AddTransaction entry={ENTRY} onChanged={onChanged} />);
    await screen.findByRole('option', { name: 'Transport' });

    expect(screen.getByLabelText('Date').value).toBe('2026-11-20');
    expect(screen.queryByRole('group', { name: 'Your usuals' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Add another' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Yesterday' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() => expect(onChanged).toHaveBeenCalledWith('Saved ₹150 · Eat Out/Order · 2 items'));
    const [put] = sent('/api/transactions/e1');
    expect(put).toMatchObject({ method: 'PUT', version: 4, date: localDay(1), amount: 150, category: 'Eat Out/Order' });
    expect('items' in put).toBe(false);                    // untouched: the split stays as it is
  });

  test('an investment saved as an expense by an earlier version: opening and saving it puts it right', async () => {
    global.fetch = api({ '/api/taxonomy': { ...TAX, Investment: ['Mutual Funds/SIP', 'Other'] } });
    const onChanged = vi.fn();
    render(<AddTransaction entry={{ ...ENTRY, category: 'Investment', description: 'index fund', items: [] }} onChanged={onChanged} />);
    await screen.findByRole('option', { name: 'Investment' });
    expect(screen.getByRole('button', { name: /^More/ }).textContent).toContain('investment');
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
    expect(sent('/api/transactions/e1')[0]).toMatchObject({ category: 'Investment', txnType: 'investment' });
  });

  test('its split can change a subcategory, or go', async () => {
    global.fetch = api();
    render(<AddTransaction entry={ENTRY} />);
    fireEvent.change(await screen.findByLabelText('Subcategory of filter coffee'), { target: { value: 'Cafe/Coffee' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(sent('/api/transactions/e1')).toHaveLength(1));
    expect(sent('/api/transactions/e1')[0].items).toEqual([
      { label: 'filter coffee', amount: 37, subcategory: 'Cafe/Coffee' }, { label: 'club sandwich', amount: 113, subcategory: null }]);

    fireEvent.click(screen.getByLabelText(/Split into 2 items/));
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(sent('/api/transactions/e1')).toHaveLength(2));
    expect(sent('/api/transactions/e1')[1].items).toEqual([]);
  });

  test('a new amount drops the split it no longer adds up to', async () => {
    global.fetch = api();
    render(<AddTransaction entry={ENTRY} />);
    await screen.findByLabelText(/Split into 2 items/);
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '160' } });
    expect(screen.queryByLabelText(/Split into/)).toBeNull();
    fireEvent.click(await screen.findByRole('button', { name: 'Save' }));
    await waitFor(() => expect('items' in sent('/api/transactions/e1')[0]).toBe(false));
  });

  test('a corrected word: says the split would go, instead of dropping it quietly', async () => {
    global.fetch = api();                                  // no new split to offer, as without the AI
    render(<AddTransaction entry={{ ...ENTRY, description: 'filter cofee (37) + club sandwich (113)' }} />);
    await screen.findByLabelText(/Split into 2 items/);
    expect(screen.queryByText(/remove its split/)).toBeNull();

    fireEvent.change(screen.getByLabelText('What'), { target: { value: 'filter coffee (37) + club sandwich (113)' } });
    expect(screen.getByText(/Checking its split/)).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Save' }).disabled).toBe(true);     // not before it's known

    expect(await screen.findByText('Saving will remove its split into 2 items.', {}, { timeout: 2500 })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Save' }).disabled).toBe(false);

    fireEvent.change(screen.getByLabelText('What'), { target: { value: 'filter cofee (37) + club sandwich (113)' } });
    expect(await screen.findByLabelText(/Split into 2 items/)).toBeTruthy();      // back as it was
    expect(screen.queryByText(/remove its split/)).toBeNull();
  });

  test('a corrected word with a new split to offer: that one is saved', async () => {
    const offered = [{ label: 'iced coffee', amount: 37, subcategory: null }, { label: 'club sandwich', amount: 113, subcategory: null }];
    global.fetch = api({ '/api/split/suggest': { items: offered } });
    render(<AddTransaction entry={ENTRY} />);
    await screen.findByLabelText(/Split into 2 items/);

    fireEvent.change(screen.getByLabelText('What'), { target: { value: 'iced coffee (37) + club sandwich (113)' } });
    await screen.findByLabelText('Subcategory of iced coffee', {}, { timeout: 2500 });
    expect(screen.queryByText(/remove its split|Checking its split/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(sent('/api/transactions/e1')[0].items).toEqual(offered));
  });

  test('a new amount says the split would go too; unticking it needs no warning', async () => {
    global.fetch = api();
    render(<AddTransaction entry={ENTRY} />);
    fireEvent.click(await screen.findByLabelText(/Split into 2 items/));
    expect(screen.queryByText(/remove its split/)).toBeNull();
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '160' } });
    expect(screen.getByText('Saving will remove its split into 2 items.')).toBeTruthy();
  });

  test('paid from a set-aside that has since closed: still shown, and kept', async () => {
    global.fetch = api();
    render(<AddTransaction entry={{ ...ENTRY, items: [], setAsideId: 9, setAsideName: 'Trip' }} />);
    const more = screen.getByRole('button', { name: /^More/ });
    expect(more.textContent).toContain('from Trip');
    fireEvent.click(more);
    expect(screen.getByRole('option', { name: 'Trip set-aside (closed)' })).toBeTruthy();
    await screen.findByRole('option', { name: 'Transport' });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(sent('/api/transactions/e1')[0].setAsideId).toBe(9));
  });

  test('Delete asks once', async () => {
    global.fetch = api();
    const onChanged = vi.fn();
    render(<AddTransaction entry={ENTRY} onChanged={onChanged} />);

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(screen.getByRole('alertdialog').textContent).toMatch(/can't be undone/);
    fireEvent.click(screen.getByRole('button', { name: 'Keep it' }));
    expect(sent('/api/transactions/e1/delete')).toEqual([]);

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    fireEvent.click(screen.getByRole('button', { name: 'Delete it' }));
    await waitFor(() => expect(onChanged).toHaveBeenCalledWith('Deleted ₹150 · Eat Out/Order'));
    expect(sent('/api/transactions/e1/delete')).toEqual([{ method: 'POST', version: 4 }]);
  });

  test('someone changed it meanwhile: says so, and nothing is lost', async () => {
    global.fetch = api({ 'PUT /api/transactions/e1': { status: 409, detail: 'This entry has changed since you opened it.' } });
    render(<AddTransaction entry={ENTRY} />);
    await screen.findByRole('option', { name: 'Transport' });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect((await screen.findByRole('alert')).textContent).toMatch(/changed since you opened it/);
    expect(screen.getByLabelText('Amount').value).toBe('150');
  });
});
