import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import Transactions from './Transactions.jsx';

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

function mockFetch(ledgerFor = (params) => (params.get('page') === '1' ? PAGE_1 : PAGE_0)) {
  return vi.fn((url) => {
    const u = new URL(String(url));
    const ok = (body) => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
    if (u.pathname === '/api/ledger') return ok(ledgerFor(u.searchParams));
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
});
