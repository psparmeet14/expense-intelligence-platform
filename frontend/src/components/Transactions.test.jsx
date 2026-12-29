import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import Transactions from './Transactions.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const line = (id, date, label, amount, extra = {}) => ({
  id, txnId: `t-${id}`, date, label, amount, txnType: 'expense', category: 'Eat Out/Order',
  subcategory: null, merchant: null, splitItem: false, entry: null, ...extra,
});

const PAGE_0 = {
  page: 0, size: 50, hasMore: true, count: 4, totalSpent: 1312.4, totalInvested: 15000,
  dayTotals: { '2026-12-06': 435 },
  lines: [
    line('i1', '2026-12-06', 'sandwich', 140, { splitItem: true, entry: 'sandwich (140) + juice (35)', subcategory: 'Restaurant' }),
    line('i2', '2026-12-06', 'juice', 35, { splitItem: true, entry: 'sandwich (140) + juice (35)' }),
  ],
};
const PAGE_1 = {
  page: 1, size: 50, hasMore: false, count: 4, totalSpent: 1312.4, totalInvested: 15000,
  dayTotals: { '2026-12-06': 435, '2026-12-05': 0 },
  lines: [
    line('t3', '2026-12-06', 'fuel', 260, { category: 'Transport' }),
    line('t4', '2026-12-05', 'card bill', 8000, { category: 'Bills', txnType: 'transfer' }),
  ],
};

function mockFetch(ledgerFor = (params) => (params.get('page') === '1' ? PAGE_1 : PAGE_0), setAsides = { items: [] }) {
  return vi.fn((url) => {
    const u = new URL(String(url));
    const ok = (body) => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
    if (u.pathname === '/api/ledger') return ok(ledgerFor(u.searchParams));
    if (u.pathname === '/api/set-asides') return ok(setAsides);
    if (u.pathname === '/api/months') return ok(['2026-11', '2026-12']);
    if (u.pathname === '/api/taxonomy') return ok({ Bills: [], 'Eat Out/Order': [] });
    return ok({});
  });
}

const ledgerCalls = () => global.fetch.mock.calls
  .map(([u]) => new URL(String(u)))
  .filter((u) => u.pathname === '/api/ledger');

describe('Transactions', () => {
  afterEach(() => vi.restoreAllMocks());

  it('groups lines by day with the day total and shows split items as their own lines', async () => {
    global.fetch = mockFetch();
    render(<Transactions />);

    const day = await screen.findByRole('region', { name: /6 Dec 2026/ });
    expect(within(day).getByText('₹435 spent')).toBeTruthy();
    expect(within(day).getByText('Sandwich')).toBeTruthy();
    expect(within(day).getByText('Juice')).toBeTruthy();
    expect(within(day).getAllByText('split')[0].getAttribute('title')).toBe('Split from: sandwich (140) + juice (35)');
    expect(screen.getByText(/4 lines/).textContent).toMatch(/₹1,312\.4 spent · ₹15,000 invested/);
  });

  it("a day's total shows only when it says more than the line under it", async () => {
    global.fetch = mockFetch(() => ({ ...PAGE_0, hasMore: false, count: 6,
      dayTotals: { '2026-12-06': 175, '2026-12-05': 260, '2026-12-04': 0, '2026-12-03': 640 },
      lines: [...PAGE_0.lines, line('a', '2026-12-05', 'fuel', 260), line('b', '2026-12-04', 'index fund', 5000, { txnType: 'investment' }),
        line('c', '2026-12-03', 'cab', 90)] }));                     // the page ended in the middle of the 3rd
    render(<Transactions />);
    const heading = async (day) => (await screen.findByRole('region', { name: day })).firstChild.textContent;
    expect(await heading(/6 Dec 2026/)).toBe('Sun, 6 Dec 2026₹175 spent');
    expect(await heading(/5 Dec 2026/)).toBe('Sat, 5 Dec 2026');      // the one line says it already
    expect(await heading(/4 Dec 2026/)).toBe('Fri, 4 Dec 2026nothing spent');
    expect(await heading(/3 Dec 2026/)).toBe('Thu, 3 Dec 2026₹640 spent');
  });

  it('Load more appends the next page, and a transfer is tagged and greyed', async () => {
    global.fetch = mockFetch();
    render(<Transactions />);
    fireEvent.click(await screen.findByRole('button', { name: /load more \(2 of 4\)/i }));

    expect(await screen.findByText('Fuel')).toBeTruthy();
    expect(ledgerCalls().at(-1).searchParams.get('page')).toBe('1');
    expect(screen.getByText('Sandwich')).toBeTruthy();   // page 0 still there
    expect(screen.getByText('transfer')).toBeTruthy();
    expect(screen.getByRole('region', { name: /5 Dec 2026/ }).textContent).toMatch(/nothing spent/);
    expect(screen.queryByRole('button', { name: /load more/i })).toBeNull();
  });

  it('search and filters reload from the first page with the query', async () => {
    global.fetch = mockFetch();
    render(<Transactions />);
    await screen.findByText('Sandwich');

    fireEvent.change(screen.getByLabelText('Search'), { target: { value: 'juice' } });
    await waitFor(() => expect(ledgerCalls().at(-1).searchParams.get('q')).toBe('juice'));

    fireEvent.change(screen.getByLabelText('Month'), { target: { value: '2026-11' } });
    await waitFor(() => expect(ledgerCalls().at(-1).searchParams.get('month')).toBe('2026-11'));
    expect(ledgerCalls().at(-1).searchParams.get('page')).toBe('0');
    expect(ledgerCalls().at(-1).searchParams.get('q')).toBe('juice');
  });

  it('says so when nothing matches', async () => {
    global.fetch = mockFetch(() => ({ ...PAGE_1, hasMore: false, count: 0, totalSpent: 0, totalInvested: 0, dayTotals: {}, lines: [] }));
    render(<Transactions />);

    expect(await screen.findByText(/No transactions match/)).toBeTruthy();
  });

  describe('paid from a set-aside (Phase 13.3)', () => {
    const SET_ASIDES = { items: [{ id: 3, name: 'Phone', balance: 36000 }] };
    // One split entry: both items share the transaction.
    const PAGE = { ...PAGE_0, hasMore: false, lines: [...PAGE_0.lines.map((l) => ({ ...l, txnId: 't-i1' })),
      line('t5', '2026-12-06', 'phone case', 900, { category: 'Shopping & Salon', setAsideId: 3, setAsideName: 'Phone' }),
      line('t6', '2026-12-06', 'salary', 50, { txnType: 'income', category: 'Income' })] };

    it('tags an expense paid from a set-aside', async () => {
      global.fetch = mockFetch(() => PAGE, SET_ASIDES);
      render(<Transactions />);
      const tag = await screen.findByText('from Phone');
      expect(tag.getAttribute('title')).toMatch(/isn't this month's everyday spending/);
    });

    it('the demo cannot open a line', async () => {
      global.fetch = mockFetch(() => PAGE, SET_ASIDES);
      render(<Transactions readOnly />);
      await screen.findByText('from Phone');
      expect(screen.queryByRole('button', { name: /sandwich/i })).toBeNull();
    });
  });

  // Phase 13.4: tap a line to change it.
  describe('opening a line', () => {
    const SET_ASIDES = { items: [{ id: 3, name: 'Phone', balance: 36000 }] };
    const PAGE = { ...PAGE_0, hasMore: false, lines: [
      ...PAGE_0.lines.map((l, i) => ({ ...l, txnId: 'imp', itemId: i + 1 })),
      line('t5', '2026-12-06', 'fuel', 260, { category: 'Transport', txnId: 'app', app: true })] };
    const IMPORTED = { id: 'imp', version: 2, app: false, date: '2026-12-06', amount: 175, txnType: 'expense', category: 'Eat Out/Order',
      subcategory: null, merchant: null, description: 'sandwich (140) + juice (35)', setAsideId: null, setAsideName: null,
      items: [{ id: 1, label: 'sandwich', amount: 140, subcategory: 'Restaurant' }, { id: 2, label: 'juice', amount: 35, subcategory: null }] };
    const MADE_HERE = { id: 'app', version: 0, app: true, date: '2026-12-06', amount: 260, txnType: 'expense', category: 'Transport',
      subcategory: null, merchant: null, description: 'fuel', items: [], setAsideId: null, setAsideName: null };
    const api = (over = {}) => routeFetch({
      '/api/ledger': PAGE, '/api/set-asides': SET_ASIDES, '/api/months': ['2026-12'],
      '/api/taxonomy': { 'Eat Out/Order': ['Beverages', 'Restaurant'], Transport: ['Fuel'] },
      '/api/transactions/imp': IMPORTED, '/api/transactions/app': MADE_HERE, ...over,
    });
    const writes = () => global.fetch.mock.calls.filter(([, o]) => o?.method && o.method !== 'GET')
      .map(([u, o]) => [o.method, new URL(String(u)).pathname, JSON.parse(o.body)]);

    it('an imported one changes only its subcategory and what it is paid from', async () => {
      global.fetch = api({ 'PATCH /api/transactions/imp/subcategory':
        { ...IMPORTED, version: 3, items: [IMPORTED.items[0], { ...IMPORTED.items[1], subcategory: 'Beverages' }] } });
      const onChanged = vi.fn();
      render(<Transactions onChanged={onChanged} />);
      fireEvent.click(await screen.findByRole('button', { name: /juice/i }));

      const sheet = within(await screen.findByRole('dialog', { name: 'Imported entry' }));
      expect(await sheet.findByText('Part of: sandwich (140) + juice (35)')).toBeTruthy();
      expect(sheet.queryByLabelText('Amount')).toBeNull();
      expect(sheet.queryByRole('button', { name: 'Delete' })).toBeNull();

      fireEvent.change(await sheet.findByLabelText('Subcategory'), { target: { value: 'Beverages' } });
      expect(await sheet.findByText('Saved.')).toBeTruthy();
      expect(sheet.getByLabelText('Subcategory').value).toBe('Beverages');
      expect(writes()).toEqual([['PATCH', '/api/transactions/imp/subcategory', { version: 2, itemId: 2, subcategory: 'Beverages' }]]);

      fireEvent.change(sheet.getByLabelText('Pay from (the whole entry)'), { target: { value: '3' } });
      await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(2));
      expect(writes()[1]).toEqual(['PATCH', '/api/transactions/imp/set-aside', { setAsideId: 3 }]);
      expect(screen.getByRole('dialog')).toBeTruthy();                     // stays open for the next change
    });

    it('one made in the app gets the whole form, and closes once saved', async () => {
      global.fetch = api();
      const onChanged = vi.fn();
      render(<Transactions onChanged={onChanged} />);
      fireEvent.click(await screen.findByRole('button', { name: /fuel/i }));

      const sheet = within(await screen.findByRole('dialog', { name: 'Change entry' }));
      fireEvent.change(await sheet.findByLabelText('Amount'), { target: { value: '280' } });
      await sheet.findByRole('option', { name: 'Transport' });
      fireEvent.click(sheet.getByRole('button', { name: 'Save' }));

      await waitFor(() => expect(onChanged).toHaveBeenCalledWith('Saved ₹280 · Transport'));
      expect(screen.queryByRole('dialog')).toBeNull();
      expect(writes()[0].slice(0, 2)).toEqual(['PUT', '/api/transactions/app']);
    });

    it('a refresh after a change brings back as many lines as were on screen', async () => {
      global.fetch = mockFetch();
      const { rerender } = render(<Transactions refreshKey={0} />);
      fireEvent.click(await screen.findByRole('button', { name: /Load more/ }));
      await screen.findByText('Card bill');

      rerender(<Transactions refreshKey={1} />);
      await waitFor(() => expect(ledgerCalls()).toHaveLength(3));
      expect(ledgerCalls()[2].searchParams.get('page')).toBe('0');
      expect(ledgerCalls()[2].searchParams.get('size')).toBe('100');
    });
  });
});
