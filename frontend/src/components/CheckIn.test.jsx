import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import Home from './Home.jsx';
import Insights from './Insights.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { currentMonth } from '../lib/format.js';
import { routeFetch } from '../testing/routeFetch.js';

/** The weekly check-in and the month's wrap-up (Phase 13.4 part D). All amounts invented. */
const MONTH = currentMonth();
const WEEK = {
  start: '2026-12-14', end: '2026-12-20', lastEntry: '2026-12-19', everythingIn: false, spent: 7450, allowed: 9300, compared: true,
  above: { category: 'Eat Out/Order', spent: 4000, usual: 2100, amount: 1900 },
  headingOver: [{ category: 'Shopping & Salon', budget: 6500, commitment: false }],
};
const WRAP_UP = {
  month: '2026-11', lastEntry: '2026-12-02', everythingIn: true, notRecorded: [],
  kept: { pct: 28.5, investedPct: 20, unspentPct: 8.5, targetPct: 20, overspent: null }, flexibleLeft: 3200, compared: true,
  different: [{ category: 'Transport', amount: 2300 }, { category: 'Groceries', amount: -1400 }],
  setAsides: [{ id: 1, name: 'Phone', added: 2500, paid: 0, balance: 17500 }], overBudget: [],
};
const BEHIND = { month: MONTH, partialMonth: true, behind: true, behindDays: 3, lastEntry: `${MONTH}-01`, items: [] };
const NONE = { week: null, wrapUp: null, backupDaysAgo: null };
const lines = (card) => [...card.children].slice(1).map((e) => e.textContent).join(' ');

/** Home with this card; `after` is what the server answers once it's done. */
function show(card, { after = NONE, routes = {}, props = {} } = {}) {
  let done = false;
  const other = routeFetch({ '/api/summary/budget-vs-actual': { month: MONTH, partialMonth: true, behind: false, items: [] },
    '/api/advisor/insights': [], '/api/taxonomy': {}, ...routes });
  global.fetch = vi.fn((url, opts) => {
    const path = String(url).replace('http://localhost:8080', '');
    if (path === '/api/check-in') return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(done ? after : card) });
    if (path === '/api/check-in/done' && !routes['POST /api/check-in/done']) {
      done = true;
      return Promise.resolve({ ok: true, status: 204, json: () => Promise.reject(new Error('empty')) });
    }
    return other(url, opts);
  });
  return render(<PrivacyProvider><Home onGo={vi.fn()} onAdd={vi.fn()} onNothingSince={vi.fn(() => Promise.resolve())} {...props} /></PrivacyProvider>);
}
const week = (over = {}) => ({ ...NONE, week: { ...WEEK, ...over } });
const month = (over = {}) => ({ ...NONE, wrapUp: { ...WRAP_UP, ...over } });
/** The card on Home is one row; `opened` presses its Check. */
const weekRow = () => screen.findByRole('region', { name: 'Your week · 14 to 20 December' });
const monthRow = () => screen.findByRole('region', { name: 'November, wrapped up' });
const opened = async (row) => { const card = await row; fireEvent.click(within(card).getByRole('button', { name: 'Check' })); return card; };
const weekCard = () => opened(weekRow());
const monthCard = () => opened(monthRow());

beforeEach(() => window.localStorage.clear());
afterEach(() => vi.restoreAllMocks());

describe("the week's check-in", () => {
  it('is one row until Check opens it in place, and Close folds it again', async () => {
    show(week({ everythingIn: true }));
    const card = await weekRow();
    expect(card.textContent).toBe('Your week is ready · 14 to 20 DecemberCheck');
    fireEvent.click(within(card).getByRole('button', { name: 'Check' }));
    expect(lines(card)).toMatch(/You spent ₹7,450/);
    fireEvent.click(within(card).getByRole('button', { name: 'Close' }));
    expect(card.textContent).toBe('Your week is ready · 14 to 20 DecemberCheck');
  });

  it('missing entries and a stopped backup show without opening it', async () => {
    show({ ...week(), backupDaysAgo: 5 });
    const card = await weekRow();
    expect(lines(card)).toMatch(/^Last entry Sat, 19 Dec\. Is everything in\?AddNothing sinceThe last backup was 5 days ago\. [^.]+\.$/);
  });

  it('says what was spent against the plan, and what stood out', async () => {
    show(week());
    const text = lines(await weekCard());
    expect(text).toMatch(/Last entry Sat, 19 Dec\. Is everything in\?/);
    expect(text).toMatch(/You spent ₹7,450 on everyday things so far\. Your plan allows about ₹9,300 a week\./);
    expect(text).toMatch(/Eat Out\/Order was ₹1,900 above your usual week\./);
    expect(text).toMatch(/Shopping & Salon is heading over its ₹6,500 budget\./);
    expect(text).not.toMatch(/Nothing stood out|backup|safe to spend/);   // the safe amount is right above it
  });

  it('leaves out what it cannot say, and says so when nothing stood out', async () => {
    const { unmount } = show(week({ everythingIn: true, above: null, headingOver: [], allowed: null }));
    let card = await weekCard();
    expect(lines(card)).toMatch(/^Everything's in up to Sun, 20 Dec\.You spent ₹7,450 on everyday things\.Nothing stood out\. Done$/);
    expect(within(card).queryByRole('button', { name: 'Add' })).toBeNull();
    unmount();

    show(week({ compared: false, above: null, headingOver: [] }));
    card = await weekCard();
    expect(lines(card)).not.toMatch(/stood out/);
  });

  it('several budgets make one line, and a commitment is called one', async () => {
    const { unmount } = show(week({ headingOver: [{ category: 'Transport', budget: 4000 }, { category: 'Groceries', budget: 7000 }, { category: 'Bills', budget: 3000, commitment: true }] }));
    let text = lines(await weekCard());
    expect(text).toMatch(/Transport, Groceries and Bills are heading over their budgets\./);
    unmount();

    show(week({ headingOver: [{ category: 'Bills', budget: 3500, commitment: true }], allowed: -200 }));
    text = lines(await weekCard());
    expect(text).toMatch(/Bills is heading over its ₹3,500 commitment\./);
    expect(text).toMatch(/Your plan leaves nothing for everyday spending\./);
  });

  it('a budget already over is said to be over, and by how much', async () => {
    const { unmount } = show(week({ headingOver: [{ category: 'Groceries', budget: 7000, over: 450 }, { category: 'Transport', budget: 4000, over: null }] }));
    let text = lines(await weekCard());
    expect(text).toMatch(/Groceries is over its ₹7,000 budget by ₹450\./);
    expect(text).toMatch(/Transport is heading over its ₹4,000 budget\./);
    unmount();

    show(week({ headingOver: [{ category: 'Groceries', budget: 7000, over: 450 }, { category: 'Transport', budget: 4000, over: 90 }] }));
    text = lines(await weekCard());
    expect(text).toMatch(/Groceries and Transport are over their budgets\./);
    expect(text).not.toMatch(/heading over/);
  });

  it('what went above a commitment has its own line, and counts as something that stood out', async () => {
    show(week({ above: null, headingOver: [], overCommitments: [{ category: 'Home', amount: 2500 }] }));
    const text = lines(await weekCard());
    expect(text).toMatch(/You spent ₹7,450 on everyday things so far\./);
    expect(text).toMatch(/Home went ₹2,500 above its commitment\./);
    expect(text).not.toMatch(/stood out/);
  });

  it('an old backup is said to the owner, not in the demo', async () => {
    const { unmount } = show({ ...week(), backupDaysAgo: 5 });
    expect(lines(await weekCard())).toMatch(/The last backup was 5 days ago/);
    unmount();
    show({ ...week(), backupDaysAgo: 5 }, { props: { readOnly: true, onAdd: undefined, onNothingSince: undefined } });
    const card = await weekCard();
    expect(lines(card)).not.toMatch(/backup/);
    expect(within(card).queryAllByRole('button').map((b) => b.textContent)).toEqual(['Close']);
    expect(lines(card)).toMatch(/Is everything in\?/);
  });

  it('asks what is missing in place of the banner; once it is all in, the banner is back', async () => {
    const onAdd = vi.fn();
    const onNothingSince = vi.fn(() => Promise.resolve());
    const routes = { '/api/summary/budget-vs-actual': BEHIND };
    const { unmount } = show(week(), { routes, props: { onAdd, onNothingSince } });
    const card = await weekRow();
    await screen.findByText('Needs attention');
    expect(screen.queryByText(/Logged up to/)).toBeNull();
    fireEvent.click(within(card).getByRole('button', { name: 'Add' }));
    fireEvent.click(within(card).getByRole('button', { name: 'Nothing since' }));
    expect(onAdd).toHaveBeenCalled();
    await waitFor(() => expect(onNothingSince).toHaveBeenCalled());
    unmount();

    show(week({ everythingIn: true }), { routes });
    await weekRow();
    expect(await screen.findByText(/Logged up to/)).toBeTruthy();
  });

  it('Nothing since that fails says why', async () => {
    show(week(), { props: { onNothingSince: vi.fn(() => Promise.reject(new Error("Can't reach your Mac. Is it awake?"))) } });
    fireEvent.click(within(await weekRow()).getByRole('button', { name: 'Nothing since' }));
    expect((await screen.findByRole('alert')).textContent).toBe("Can't reach your Mac. Is it awake?");
  });

  it('Done saves that week and the card goes; the banner comes back', async () => {
    show(week(), { routes: { '/api/summary/budget-vs-actual': BEHIND } });
    fireEvent.click(within(await weekCard()).getByRole('button', { name: 'Done' }));
    await waitFor(() => expect(screen.queryByText(/Your week/)).toBeNull());
    const call = global.fetch.mock.calls.find(([u]) => String(u).endsWith('/api/check-in/done'));
    expect(call[1].method).toBe('POST');
    expect(JSON.parse(call[1].body)).toEqual({ kind: 'week', start: '2026-12-14' });
    expect(await screen.findByText(/Logged up to/)).toBeTruthy();
  });

  it('Done that fails keeps the card, says why, and can be tapped again', async () => {
    show(week(), { routes: { 'POST /api/check-in/done': { status: 503, detail: 'Not now' } } });
    const card = await weekCard();
    fireEvent.click(within(card).getByRole('button', { name: 'Done' }));
    expect((await within(card).findByRole('alert')).textContent).toBe('Not now');
    expect(within(card).getByRole('button', { name: 'Done' }).disabled).toBe(false);
  });

  it('hidden salary: masks the plan, and does not say whether it leaves anything', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    const { unmount } = show(week());
    const under = lines(await weekCard());
    expect(under).toMatch(/You spent ₹7,450 on everyday things so far\. Your plan allows about ₹ •••••• a week\./);
    expect(under).not.toMatch(/9,300/);
    expect(under).toMatch(/₹1,900 above your usual week/);
    unmount();

    show(week({ allowed: -200 }));
    expect(lines(await weekCard())).toBe(under);
  });
});

describe("last month's wrap-up", () => {
  it('says what was kept, how the plan went, what was different, and the set-asides', async () => {
    show(month());
    const text = lines(await monthCard());
    expect(text).toMatch(/^Everything's in for November\./);
    expect(text).toMatch(/You kept 28\.5% of your salary: 20% invested \+ 8\.5% unspent\. Your target is 20%\./);
    expect(text).toMatch(/₹3,200 of flexible money was left over\./);
    expect(text).toMatch(/Transport₹2,300 more/);
    expect(text).toMatch(/Groceries₹1,400 less/);
    expect(text).toMatch(/Phone₹2,500 added · nothing paid · ₹17,500 saved/);
    expect(text).not.toMatch(/three months/);
  });

  it('is one row until Check; what is missing shows without opening it', async () => {
    const { unmount } = show(month());
    expect((await monthRow()).textContent).toBe('Your November wrap-up is readyCheck');
    unmount();
    show(month({ notRecorded: ['Bills'] }));
    expect(lines(await monthRow())).toBe('Nothing recorded for Bills yet. Is everything in for November?Add');
  });

  it('asks for a missing bill without offering Nothing since, which is about the last entry', async () => {
    const { unmount } = show(month({ notRecorded: ['Bills'] }));
    let card = await monthCard();
    expect(lines(card)).toMatch(/Nothing recorded for Bills yet\. Is everything in for November\?/);
    expect(within(card).getByRole('button', { name: 'Add' })).toBeTruthy();
    expect(within(card).queryByRole('button', { name: 'Nothing since' })).toBeNull();
    unmount();

    show(month({ everythingIn: false, lastEntry: '2026-11-28', notRecorded: ['Bills', 'Rent'] }));
    card = await monthCard();
    expect(lines(card)).toMatch(/Last entry Sat, 28 Nov\. Nothing recorded for Bills and Rent yet\. Is everything in/);
    expect(within(card).getByRole('button', { name: 'Nothing since' })).toBeTruthy();
  });

  it('words the other ways a month can go', async () => {
    const { unmount } = show(month({ kept: { pct: 25, investedPct: 30.5, unspentPct: -5.5, targetPct: null, overspent: null }, flexibleLeft: -1800, different: [], setAsides: [] }));
    let text = lines(await monthCard());
    expect(text).toMatch(/You kept 25% of your salary: 30\.5% invested − 5\.5% taken from earlier savings\./);
    expect(text).toMatch(/You went ₹1,800 over your flexible money\./);
    expect(text).toMatch(/Every category was close to its typical month\./);
    expect(text).not.toMatch(/target|Set-asides/);
    unmount();

    show(month({ kept: { pct: -5, investedPct: 0, unspentPct: -5, targetPct: 20, overspent: 5000 }, flexibleLeft: null, compared: false, different: [] }));
    text = lines(await monthCard());
    expect(text).toMatch(/You spent ₹5,000 more than your salary\./);
    expect(text).not.toMatch(/flexible|typical/);
  });

  it('a budget missed three months in a row leads to Plan', async () => {
    const onGo = vi.fn();
    show(month({ month: '2026-12', overBudget: ['Transport', 'Groceries'] }), { props: { onGo } });
    const card = await opened(screen.findByRole('region', { name: 'December, wrapped up' }));
    expect(lines(card)).toMatch(/For January: Transport and Groceries went over their budgets three months in a row\./);
    fireEvent.click(within(card).getByRole('button', { name: 'Open Plan' }));
    expect(onGo).toHaveBeenCalledWith('plan');
  });

  it("Done brings the week's check-in, if that is waiting", async () => {
    show(month(), { after: week() });
    fireEvent.click(within(await monthCard()).getByRole('button', { name: 'Done' }));
    const next = await weekCard();                        // folded again, like any new card
    const call = global.fetch.mock.calls.find(([u]) => String(u).endsWith('/api/check-in/done'));
    expect(JSON.parse(call[1].body)).toEqual({ kind: 'month', start: '2026-11-01' });
    expect(within(next).getByRole('button', { name: 'Done' }).disabled).toBe(false);
    expect(screen.queryByText(/wrapped up/)).toBeNull();
  });

  it('hidden salary: nothing about what was kept or how the plan went, over or not', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    const { unmount } = show(month());
    const under = lines(await monthCard());
    expect(under).toMatch(/What you kept, and how your plan went, are hidden with your salary\./);
    expect(under).not.toMatch(/28\.5|3,200|%/);
    expect(under).toMatch(/Transport₹2,300 more/);
    expect(under).toMatch(/₹17,500 saved/);
    unmount();

    show(month({ flexibleLeft: -1800, kept: { ...WRAP_UP.kept, overspent: 900 } }));
    expect(lines(await monthCard())).toBe(under);
  });
});

describe('the wrap-up in Insights', () => {
  beforeEach(() => { globalThis.ResizeObserver ??= class { observe() {} unobserve() {} disconnect() {} }; });

  const insights = (picked, wrapUp) => {
    global.fetch = routeFetch({ '/api/wrap-up': wrapUp, '/api/advisor/insights': [], '/api/summary/trend': { points: [] },
      '/api/salary/month': { month: picked, salary: null },
      '/api/summary/budget-vs-actual': { month: picked, items: [] }, '/api/summary/by-category': { month: picked, totalSpent: 0, items: [] },
      '/api/summary/category-averages': { categories: [], investment: null } });
    return render(<PrivacyProvider><Insights months={['2026-01', MONTH]} month={picked} onMonth={() => {}} /></PrivacyProvider>);
  };

  it('a past month has it without buttons, or anything about the month ahead', async () => {
    insights('2026-01', { ...WRAP_UP, month: '2026-01', notRecorded: ['Bills'], overBudget: ['Transport'] });
    const card = await screen.findByRole('region', { name: 'January, wrapped up' });
    expect(lines(card)).toMatch(/^Nothing recorded for Bills\.You kept 28\.5%/);
    expect(lines(card)).not.toMatch(/Is everything in|For February/);
    expect(within(card).queryAllByRole('button')).toHaveLength(0);
  });

  it('this month has none, and none is asked for', async () => {
    insights(MONTH, WRAP_UP);
    await screen.findByText('What to watch');
    expect(global.fetch.mock.calls.some(([u]) => String(u).includes('/api/wrap-up'))).toBe(false);
    expect(screen.queryByText(/wrapped up/)).toBeNull();
  });
});
