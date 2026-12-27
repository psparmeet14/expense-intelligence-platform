import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within, act } from '@testing-library/react';
import { routeFetch } from './testing/routeFetch.js';
import { currentMonth } from './lib/format.js';

// The add form has its own tests; here it only needs to report a save.
vi.mock('./components/AddTransaction.jsx', () => ({
  default: ({ onCreated, note }) => {
    const saved = { id: 'new-1', version: 0, what: '₹120 · Groceries' };
    return (
      <>
        <button type="button" onClick={() => onCreated(saved, false)}>fake save</button>
        <button type="button" onClick={() => onCreated(saved, true)}>fake save another</button>
        {note}
      </>
    );
  },
}));

import App from './App.jsx';

const MONTH = currentMonth();
const OWNER = { authenticated: true, username: 'owner', role: 'OWNER', loginRequired: false, demoLogin: false };
const DEMO = { authenticated: true, username: 'demo', role: 'DEMO', loginRequired: true, demoLogin: true };
const SALARY = { month: MONTH, current: true, salary: 100000, spent: 42000, invested: 20000, left: 38000,
  commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000, everydaySpent: 9800, flexibleLeft: 31200, perDay: 1200,
  daysLeft: 26, daysInMonth: 31, typicalMonth: 19000, projectedLeft: 9000, behind: false };

function api(auth = OWNER) {
  return routeFetch({
    '/api/auth/me': auth,
    '/api/months': ['2026-10', '2026-11', MONTH],
    '/api/salary/month': SALARY,
    '/api/advisor/insights': [],
    '/api/review/queue': { items: [] },
    '/api/splits/queue': { items: [] },
    '/api/taxonomy': { Groceries: [] },
    '/api/ledger': { page: 0, size: 50, hasMore: false, count: 0, totalSpent: 0, totalInvested: 0, lines: [] },
    '/api/salary': { month: MONTH, currency: 'INR', salary: 100000, since: '2025-03' },
    '/api/budgets': { month: MONTH, currency: 'INR', items: [] },
    '/api/plan': { month: MONTH, currency: 'INR', salary: 100000, commitmentsSet: false, commitments: 0, setAsides: 0 },
    '/api/set-asides': { month: MONTH, currency: 'INR', items: [], monthlyTotal: 0, suggestion: null },
    '/api/profile': { birthYear: 1994, savingsTargetPct: 20, liquidSavings: null, version: 0 },
    '/api/summary/budget-vs-actual': { month: MONTH, currency: 'INR', partialMonth: true, daysElapsed: 13,
      daysInMonth: 31, behind: false, items: [] },
  });
}

const h1 = () => screen.getByRole('heading', { level: 1 }).textContent;

/** Phone layout: useIsMobile reads matchMedia, which jsdom doesn't have. */
function asPhone() {
  window.matchMedia = vi.fn(() => ({ matches: true, addEventListener() {}, removeEventListener() {} }));
}

describe('App shell', () => {
  beforeEach(() => { window.location.hash = ''; window.localStorage.clear(); delete window.matchMedia; });
  afterEach(() => vi.restoreAllMocks());

  it('opens on Home, and a tab change is kept in the address', async () => {
    global.fetch = api();
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    expect(h1()).toBe('Home');

    fireEvent.click(screen.getByRole('button', { name: 'Plan' }));
    expect(window.location.hash).toBe('#plan');
    expect(h1()).toBe('Plan');
  });

  it('an address with a tab opens that tab; anything else opens Home', async () => {
    window.location.hash = '#activity';
    global.fetch = api();
    const { unmount } = render(<App />);
    await waitFor(() => expect(h1()).toBe('Activity'));
    unmount();

    window.location.hash = '#nowhere';
    render(<App />);
    await waitFor(() => expect(h1()).toBe('Home'));
  });

  it('the back button (a hash change) switches the tab', async () => {
    global.fetch = api();
    render(<App />);
    await waitFor(() => expect(h1()).toBe('Home'));

    act(() => {
      window.location.hash = '#insights';
      window.dispatchEvent(new HashChangeEvent('hashchange'));
    });
    expect(h1()).toBe('Insights');
  });

  it('Add opens the form over the current tab, and closing returns to it', async () => {
    window.location.hash = '#plan';
    global.fetch = api();
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '+ Add expense' }));

    expect(screen.getByRole('dialog', { name: 'Add expense' })).toBeTruthy();
    expect(h1()).toBe('Plan');
    fireEvent.click(screen.getByRole('button', { name: 'Close' }));
    expect(screen.queryByRole('dialog', { name: 'Add expense' })).toBeNull();
    expect(h1()).toBe('Plan');
  });

  it('a save closes the form, refreshes the figures and says what was added', async () => {
    global.fetch = api();
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    const salaryCalls = () => global.fetch.mock.calls.filter(([u]) => String(u).includes('/api/salary/month')).length;
    const before = salaryCalls();

    fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
    fireEvent.click(screen.getByRole('button', { name: 'fake save' }));

    expect(screen.queryByRole('dialog', { name: 'Add expense' })).toBeNull();
    expect(screen.getByRole('status').textContent).toBe('Added ₹120 · Groceries');
    await waitFor(() => expect(salaryCalls()).toBeGreaterThan(before));
  });

  it('Undo sits on the note for eight seconds, and takes the entry back', async () => {
    global.fetch = api();
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    try {
      const add = () => {
        fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
        fireEvent.click(screen.getByRole('button', { name: 'fake save' }));
      };
      add();
      act(() => vi.advanceTimersByTime(7900));
      expect(screen.getByRole('button', { name: 'Undo' })).toBeTruthy();
      act(() => vi.advanceTimersByTime(200));
      expect(screen.queryByRole('button', { name: 'Undo' })).toBeNull();
      add();
    } finally {
      vi.useRealTimers();
    }

    fireEvent.click(screen.getByRole('button', { name: 'Undo' }));
    expect(screen.queryByRole('button', { name: 'Undo' })).toBeNull();      // a double tap can't undo twice
    await waitFor(() => expect(screen.getByRole('status').textContent).toBe('Removed ₹120 · Groceries'));
    const undone = global.fetch.mock.calls.filter(([u]) => String(u).endsWith('/api/transactions/new-1/delete'));
    expect(undone.map(([, o]) => [o.method, JSON.parse(o.body)])).toEqual([['POST', { version: 0 }]]);
  });

  it('Add another keeps the form open, with the note inside it', async () => {
    global.fetch = api();
    render(<App />);
    fireEvent.click(await screen.findByRole('button', { name: '+ Add expense' }));
    fireEvent.click(screen.getByRole('button', { name: 'fake save another' }));

    const sheet = screen.getByRole('dialog', { name: 'Add expense' });
    expect(within(sheet).getByRole('status').textContent).toBe('Added ₹120 · Groceries');
    expect(within(sheet).getByRole('button', { name: 'Undo' })).toBeTruthy();
    expect(screen.getAllByRole('status')).toHaveLength(1);                  // not twice
  });

  it('Nothing since marks it logged up to today and refreshes the figures', async () => {
    const routes = { month: MONTH, currency: 'INR', partialMonth: true, daysElapsed: 1, daysInMonth: 31,
      behind: true, behindDays: 8, lastEntry: `${MONTH}-01`, items: [] };
    const base = api();
    global.fetch = vi.fn((url, opts) => (String(url).includes('budget-vs-actual')
      ? Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(routes) }) : base(url, opts)));
    render(<App />);
    const asked = () => global.fetch.mock.calls.filter(([u]) => String(u).includes('/api/salary/month')).length;
    fireEvent.click(await screen.findByRole('button', { name: 'Nothing since' }));

    expect(await screen.findByText('Logged up to today')).toBeTruthy();
    expect(global.fetch.mock.calls.some(([u, o]) => String(u).endsWith('/api/entries/caught-up') && o.method === 'POST')).toBe(true);
    await waitFor(() => expect(asked()).toBeGreaterThan(1));
  });

  it('the eye hides and shows salary figures', async () => {
    global.fetch = api();
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });

    fireEvent.click(screen.getByRole('button', { name: 'Hide salary figures' }));
    expect(screen.getByText('₹ •••••• a day')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Show salary figures' }).getAttribute('aria-pressed')).toBe('true');

    fireEvent.click(screen.getByRole('button', { name: 'Show salary figures' }));
    expect(screen.getByText('1,200 a day', { exact: false })).toBeTruthy();
  });

  it('phone: the four tabs sit in a bottom bar with + in the middle', async () => {
    asPhone();
    global.fetch = api();
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });

    const nav = screen.getByRole('navigation', { name: 'Main' });
    const labels = [...nav.querySelectorAll('button')].map((b) => b.getAttribute('aria-label') || b.textContent);
    expect(labels).toEqual(['Home', 'Activity', 'Add expense', 'Plan', 'Insights']);
    expect(screen.queryByRole('button', { name: '+ Add expense' })).toBeNull();   // the header button is desktop only

    fireEvent.click(screen.getByRole('button', { name: 'Insights' }));
    expect(window.location.hash).toBe('#insights');
  });

  it('demo: nothing offers to add, and the account menu says read-only', async () => {
    asPhone();
    global.fetch = api(DEMO);
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });

    expect(screen.queryByRole('button', { name: /add expense/i })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Account: demo · read-only' }));
    expect(screen.getByRole('menu').textContent).toMatch(/Logged in as demo · read-only/);
    expect(screen.getByRole('menuitem', { name: 'Log out' })).toBeTruthy();
  });
});
