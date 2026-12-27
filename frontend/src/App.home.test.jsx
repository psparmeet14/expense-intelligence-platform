import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import App from './App.jsx';
import { fakeMac } from './testing/fakeMac.js';
import { routeFetch } from './testing/routeFetch.js';
import { currentMonth, localDay } from './lib/format.js';
import { waiting } from './lib/outbox.js';

/**
 * The home build (Phase 13.4 part B), with the real add form and a Mac that falls asleep, wakes up,
 * and refuses. All amounts invented.
 */
const MONTH = currentMonth();
const OWNER = { authenticated: true, username: 'owner', role: 'OWNER', loginRequired: true, demoLogin: false };
const SIGNED_OUT = { authenticated: false, loginRequired: true, demoLogin: false };
const SALARY = { month: MONTH, current: true, salary: 100000, spent: 42000, invested: 20000, left: 38000,
  commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000, everydaySpent: 9800, flexibleLeft: 31200, perDay: 1200,
  daysLeft: 26, daysInMonth: 31, typicalMonth: 19000, projectedLeft: 9000, behind: false };

describe('the app when the Mac may be asleep', () => {
  let mac; let me;

  beforeEach(() => {
    window.location.hash = '';
    window.localStorage.clear();
    vi.stubEnv('VITE_HOME', '1');
    vi.useFakeTimers({ shouldAdvanceTime: true });
    mac = fakeMac();
    me = OWNER;
    const routes = () => routeFetch({
      '/api/auth/me': me, '/api/months': [MONTH], '/api/salary/month': SALARY, '/api/advisor/insights': [],
      '/api/profile': { birthYear: 1990, savingsTargetPct: 20, liquidSavings: null, version: 1 },
      '/api/budgets': { month: MONTH, commitmentsSet: true, items: [] },
      '/api/taxonomy': { 'Eat Out/Order': [], Transport: ['Metro'] }, '/api/set-asides': { items: [] },
      '/api/entries/usuals': [{ label: 'filter coffee', amount: 37, category: 'Eat Out/Order', subcategory: null }],
      '/api/summary/budget-vs-actual': { month: MONTH, currency: 'INR', partialMonth: true, daysElapsed: 13, daysInMonth: 31, behind: false, items: [] },
    });
    global.fetch = vi.fn((url, opts) => (mac.mode === null && !/\/api\/transactions(\/|$)/.test(String(url))
      ? routes()(url, opts) : mac.fetch(url, opts)));
  });
  afterEach(() => { vi.useRealTimers(); vi.unstubAllEnvs(); vi.restoreAllMocks(); });

  const pass = (ms) => act(() => vi.advanceTimersByTimeAsync(ms));
  const backToTheApp = () => act(async () => { document.dispatchEvent(new Event('visibilitychange')); });
  const figures = () => screen.queryByText('1,200 a day', { exact: false });
  const cantReach = () => screen.findByRole('heading', { name: "Can't reach your Mac" });
  const asked = (path) => global.fetch.mock.calls.filter(([u]) => String(u).endsWith(path)).length;

  async function openAwake() {
    const view = render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    await waitFor(() => expect(window.localStorage.getItem('eip.kept /api/entries/usuals')).toBeTruthy());
    return view;
  }

  async function addTheCoffee() {
    fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Filter coffee ₹37' }));
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
  }

  it('asleep on opening: three taps add an expense, and it arrives once when the Mac is back', async () => {
    (await openAwake()).unmount();
    mac.mode = 'asleep';
    render(<App />);
    await cantReach();
    expect(figures()).toBeNull();
    expect(screen.queryByRole('navigation')).toBeNull();

    await addTheCoffee();
    expect((await screen.findByRole('status')).textContent).toBe('Saved on this browser · 1 waiting');
    expect(within(screen.getByRole('list', { name: 'Waiting to be sent' })).getByText('Filter coffee')).toBeTruthy();
    expect(mac.entries.size).toBe(0);

    mac.mode = null;
    await backToTheApp();
    await pass(2500);
    expect((await screen.findByText('1 waiting entry added')).getAttribute('role')).toBe('status');
    expect(figures()).toBeTruthy();
    expect([...mac.entries.values()].map((e) => [e.amount, e.category, e.date])).toEqual([[37, 'Eat Out/Order', localDay()]]);
    expect(waiting()).toEqual([]);
    expect(screen.queryByRole('button', { name: /waiting to be sent/ })).toBeNull();
  });

  it('falls asleep while the app is open: the entry is kept, and the old figures go away', async () => {
    await openAwake();
    mac.mode = 'asleep';
    await addTheCoffee();
    expect((await screen.findByRole('status')).textContent).toBe('Saved on this browser · 1 waiting');
    await pass(2500);
    await cantReach();
    expect(figures()).toBeNull();
  });

  it('stops answering while the app is in use: it says so, instead of loading forever', async () => {
    await openAwake();
    mac.mode = 'silent';
    fireEvent.click(screen.getByRole('button', { name: 'Plan' }));
    await pass(10000);                      // a page's own figures get longer than the first question
    await pass(13000);
    await cantReach();
    expect(screen.getByRole('button', { name: '+ Add expense' })).toBeTruthy();
  });

  it('logging out without the Mac does not pretend: still signed in, and it says why', async () => {
    await openAwake();
    mac.mode = 'asleep';
    fireEvent.click(screen.getByRole('button', { name: /^Account/ }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));
    await pass(2500);
    await cantReach();
    expect(window.localStorage.getItem('eip.kept /api/entries/usuals')).toBeTruthy();
  });

  it('one hiccup on returning changes nothing; the figures are read again', async () => {
    await openAwake();
    const before = asked('/api/salary/month');
    mac.mode = 'asleep';
    await backToTheApp();
    mac.mode = null;
    await pass(2500);
    expect(figures()).toBeTruthy();
    await waitFor(() => expect(asked('/api/salary/month')).toBeGreaterThan(before));
  });

  it('what is half typed survives the Mac coming back', async () => {
    (await openAwake()).unmount();
    mac.mode = 'asleep';
    render(<App />);
    await cantReach();
    fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '58' } });
    mac.mode = null;
    await pass(30000);
    await waitFor(() => expect(figures()).toBeTruthy());
    expect(screen.getByLabelText('Amount').value).toBe('58');
  });

  it('what is half typed survives finding out that a sign-in is needed, and is sent after it', async () => {
    (await openAwake()).unmount();
    mac.mode = 'asleep';
    render(<App />);
    await cantReach();
    fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
    fireEvent.change(screen.getByLabelText('Amount'), { target: { value: '58' } });
    me = SIGNED_OUT;
    mac.mode = null;
    await pass(30000);
    expect(screen.getByLabelText('Amount').value).toBe('58');
    fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'Transport' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));

    await screen.findByRole('heading', { name: 'Sign in' });
    expect(screen.getByText('1 waiting to be sent. Sign in to send it.')).toBeTruthy();
    expect(waiting().map((e) => [e.body.amount, e.body.category])).toEqual([[58, 'Transport']]);
  });

  it('the sign-in ends while the app is open: the expense is kept, and the sign-in screen comes', async () => {
    await openAwake();
    mac.mode = 401;
    await addTheCoffee();
    await screen.findByRole('heading', { name: 'Sign in' });
    expect(screen.getByText('1 waiting to be sent. Sign in to send it.')).toBeTruthy();
    expect(waiting().map((e) => e.body.amount)).toEqual([37]);
  });

  it('the sign-in ends, and another page is asked for: the sign-in screen comes', async () => {
    await openAwake();
    mac.mode = 401;
    fireEvent.click(screen.getByRole('button', { name: 'Activity' }));
    await screen.findByRole('heading', { name: 'Sign in' });
  });

  it('a half-typed change on a page is still there when the Mac is back', async () => {
    await openAwake();
    fireEvent.click(screen.getByRole('button', { name: 'Plan' }));
    fireEvent.change(await screen.findByDisplayValue('1990'), { target: { value: '1985' } });
    mac.mode = 'asleep';
    await backToTheApp();
    await pass(2500);
    await cantReach();
    expect(screen.queryByRole('button', { name: 'Save profile' })).toBeNull();     // out of sight meanwhile
    mac.mode = null;
    await pass(30000);
    expect(screen.getByRole('button', { name: 'Save profile' })).toBeTruthy();
    expect(screen.getByDisplayValue('1985')).toBeTruthy();
  });

  it('a page nothing was typed on is read again when the Mac is back', async () => {
    await openAwake();
    fireEvent.click(screen.getByRole('button', { name: 'Plan' }));
    await screen.findByDisplayValue('1990');
    mac.mode = 'asleep';
    await backToTheApp();
    await pass(2500);
    await cantReach();
    const before = asked('/api/profile');
    mac.mode = null;
    await pass(30000);
    await screen.findByDisplayValue('1990');
    expect(asked('/api/profile')).toBe(before + 1);
  });

  it('a half-typed sign-in is still there when the Mac is back', async () => {
    me = SIGNED_OUT;
    render(<App />);
    fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'owner' } });
    mac.mode = 'asleep';
    await backToTheApp();
    await pass(2500);
    await cantReach();
    mac.mode = null;
    await pass(30000);
    expect(screen.getByLabelText('Username').value).toBe('owner');
  });

  it('a log-out whose reply is lost still clears the kept usuals', async () => {
    await openAwake();
    const real = global.fetch;
    global.fetch = vi.fn((url, opts) => {
      if (!String(url).endsWith('/api/auth/logout')) return real(url, opts);
      me = SIGNED_OUT;
      return Promise.reject(new TypeError('Load failed'));
    });
    fireEvent.click(screen.getByRole('button', { name: /^Account/ }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));
    await screen.findByRole('heading', { name: 'Sign in' });
    expect(window.localStorage.getItem('eip.kept /api/entries/usuals')).toBeNull();
    expect(window.localStorage.getItem('eip.kept /api/taxonomy')).toBeNull();
  });

  it('never opened here before: it says so, without a form that could not be filled in', async () => {
    mac.mode = 'asleep';
    render(<App />);
    await cantReach();
    expect(screen.queryByRole('button', { name: '+ Add expense' })).toBeNull();
    mac.mode = null;
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    await screen.findByText('1,200 a day', { exact: false });
  });

  it('a slow answer: adding is offered while it asks', async () => {
    (await openAwake()).unmount();
    mac.mode = 'silent';
    render(<App />);
    await pass(600);
    expect(screen.getByRole('heading', { name: 'Reaching your Mac…' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '+ Add expense' })).toBeTruthy();
    await pass(5000);
    await cantReach();
  });

  it('what the server refuses is shown in the form, and not kept', async () => {
    await openAwake();
    mac.mode = null;
    const real = global.fetch;
    global.fetch = vi.fn((url, opts) => {
      if (opts?.method !== 'POST' || !String(url).endsWith('/api/transactions')) return real(url, opts);
      mac.mode = 422;
      return mac.fetch(url, opts).finally(() => { mac.mode = null; });
    });
    await addTheCoffee();
    expect((await screen.findByRole('alert')).textContent).toBe('refused: 422');
    expect(waiting()).toEqual([]);
  });

  it('the count opens the list; Remove asks once', async () => {
    await openAwake();
    const real = global.fetch;
    global.fetch = vi.fn((url, opts) => (opts?.method === 'POST' ? Promise.reject(new TypeError('Load failed')) : real(url, opts)));
    await addTheCoffee();
    fireEvent.click(await screen.findByRole('button', { name: '1 waiting to be sent' }));
    const sheet = screen.getByRole('dialog', { name: 'Waiting on this browser' });
    fireEvent.click(within(sheet).getByRole('button', { name: 'Remove Filter coffee' }));
    fireEvent.click(within(sheet).getByRole('button', { name: 'Keep it' }));
    expect(waiting()).toHaveLength(1);
    fireEvent.click(within(sheet).getByRole('button', { name: 'Remove Filter coffee' }));
    fireEvent.click(within(sheet).getByRole('button', { name: 'Remove it' }));
    expect(waiting()).toEqual([]);
    expect(within(sheet).getByText(/Nothing is waiting/)).toBeTruthy();
  });

  it('logging out clears the kept usuals, not what is waiting; the sign-in screen says so', async () => {
    await openAwake();
    window.localStorage.setItem('eip.waiting', JSON.stringify([{ body: { id: 'a', amount: 37, date: localDay(), category: 'Transport' }, what: 'a' }]));
    me = SIGNED_OUT;
    fireEvent.click(screen.getByRole('button', { name: /^Account/ }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));
    await screen.findByRole('heading', { name: 'Sign in' });
    expect(screen.getByText('1 waiting to be sent. Sign in to send it.')).toBeTruthy();
    expect(screen.queryByText(/demo/i)).toBeNull();
    expect(window.localStorage.getItem('eip.kept /api/entries/usuals')).toBeNull();
    expect(waiting()).toHaveLength(1);
  });

  it('an answer still on its way at log-out is not kept after it', async () => {
    let answer;
    const real = global.fetch;
    global.fetch = vi.fn((url, opts) => (String(url).endsWith('/api/entries/usuals')
      ? new Promise((resolve) => { answer = () => resolve({ ok: true, status: 200, json: () => Promise.resolve([]) }); }) : real(url, opts)));
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    me = SIGNED_OUT;
    fireEvent.click(screen.getByRole('button', { name: /^Account/ }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Log out' }));
    await screen.findByRole('heading', { name: 'Sign in' });
    await act(async () => answer());
    expect(window.localStorage.getItem('eip.kept /api/entries/usuals')).toBeNull();
  });

  it('outside the home build nothing is kept: a failed save says so, as before', async () => {
    vi.stubEnv('VITE_HOME', '');
    render(<App />);
    await screen.findByText('1,200 a day', { exact: false });
    fireEvent.click(screen.getByRole('button', { name: '+ Add expense' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Filter coffee ₹37' }));
    mac.mode = 'asleep';
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Load failed');
    expect(waiting()).toEqual([]);
    expect(window.localStorage.getItem('eip.kept /api/taxonomy')).toBeNull();
  });
});
