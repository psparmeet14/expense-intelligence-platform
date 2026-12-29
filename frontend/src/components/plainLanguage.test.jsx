import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import BudgetVsActual from './BudgetVsActual.jsx';
import MonthPicker from './MonthPicker.jsx';
import CategoryAverages from './CategoryAverages.jsx';
import SalaryCard from './SalaryCard.jsx';
import Home from './Home.jsx';
import Activity from './Activity.jsx';
import Plan from './Plan.jsx';
import Insights from './Insights.jsx';
import AffordCheck from './AffordCheck.jsx';
import AddTransaction from './AddTransaction.jsx';
import { CantReach, WaitingList } from './Waiting.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

/**
 * Phase 13.1 guard, extended to every tab in 13.2: the app speaks plain language. Internal terms
 * (view numbers, "projected", "partial", "trailing", "caps", "extrapolated", "median", and the
 * insight type codes) must not reach the screen. Renders each component or tab with invented
 * data and scans its visible text and hover text (title attributes).
 *
 * Phase 13.3 adds the new screens (this month's plan, commitments, set-asides, Pay from, the
 * afford check's Why? rows) and the server's field names and band codes, plus NaN and
 * "undefined", which would mean a figure the client failed to format.
 */
const RETIRED = new RegExp([
  /\bview [123]\b|\bproj\b|projected|partial|trailing|\bcaps\b|extrapolat|median/.source,
  /budget[ _]breach|\bdrift\b|savings[ _]gap|subscription[ _]creep/.source,
  /\bpending\b|\bconf\b|confidence|rule layer|categori[sz]ation/.source,
  /setAside|set_aside|flexibleLeft|everydaySpent|commitmentsSet|everythingIn|notRecorded|overBudget|headingOver|overCommitments|profile[ _]incomplete|\bNaN\b|undefined/.source,
].join('|'), 'i');

const now = new Date();
const CUR = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
const before = new Date(now.getFullYear(), now.getMonth(), 0);   // last day of the previous month
const PREV_DAY = `${before.getFullYear()}-${String(before.getMonth() + 1).padStart(2, '0')}-${String(before.getDate()).padStart(2, '0')}`;

/** What the user can read: the text plus every hover title. */
const onScreen = (container) => container.textContent + ' '
  + [...container.querySelectorAll('[title]')].map((e) => e.getAttribute('title')).join(' ');

const item = (over) => ({
  category: 'Eat Out/Order', budget: 8000, actual: 2100, delta: 5900, pctUsed: 26.3, goalType: 'cap',
  status: 'UNDER', projectedActual: 9300, projectedPctUsed: 116.3, projectedStatus: 'OVER', attention: 'HEADING_OVER', ...over,
});
const BVA = {
  month: CUR, currency: 'INR', partialMonth: true, daysElapsed: 5, daysInMonth: 31,
  lastEntry: `${CUR}-05`, behindDays: 8, behind: true,
  items: [item(), item({ category: 'Groceries', projectedStatus: 'UNDER', projectedActual: 3500, fromSetAsides: 1800, attention: null }),
    item({ category: 'Investment', goalType: 'target', status: 'SHORT', projectedStatus: 'MET', delta: -5000, commitment: true, attention: null }),
    item({ category: 'Utilities', budget: 2500, actual: 1200, delta: 1300, projectedActual: 2300, projectedStatus: 'UNDER', commitment: true, attention: null })],
  commitments: { total: 10500, paid: 3300 },
};

describe('plain language on the Overview', () => {
  afterEach(() => vi.restoreAllMocks());

  it('budget bars, current month', () => {
    const { container } = render(<BudgetVsActual month={CUR} data={BVA} />);
    fireEvent.click(screen.getByRole('button', { name: /^Commitments/ }));
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/Spending vs budget/);
    expect(container.textContent).toMatch(/Heading over.*At this pace, about ₹9,300 by month-end\./);
    expect(container.textContent).toMatch(/So far, to 5 [A-Z][a-z]{2}\./);
  });

  it('budget bars, past month', () => {
    const { container } = render(<BudgetVsActual month="2026-05" data={{ ...BVA, month: '2026-05', partialMonth: false, behind: false,
      items: [item({ attention: 'OVER', actual: 8400, projectedActual: 8400, delta: -400 }), item({ category: 'Investment', attention: 'SHORT', goalType: 'target', delta: -5000, projectedActual: 2100 })] }} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/Over by ₹400.*Short by ₹5,000/);
  });

  it('budget bars, current month with no everyday spending recorded yet', () => {
    const data = { ...BVA, daysElapsed: 0, lastEntry: PREV_DAY, behindDays: 3,
      items: [item({ actual: 0, projectedActual: 0, projectedStatus: 'UNDER', attention: null })] };
    const { container } = render(<BudgetVsActual month={CUR} data={data} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/No everyday spending recorded yet\./);
    expect(container.textContent).not.toMatch(/So far, to|At this pace/);   // no date from last month, and no pace yet
  });

  it('month picker', () => {
    const { container } = render(<MonthPicker months={['2026-05', CUR]} value={CUR} onChange={() => {}} />);
    expect(onScreen(container)).not.toMatch(RETIRED);
    expect(container.textContent).toMatch(/IN PROGRESS/);
  });

  it('category averages', () => {
    const data = {
      window12: { from: '2025-07', to: '2026-06', months: 12 }, windowAll: { from: '2025-03', to: '2026-06', months: 16 },
      excludedPartialMonth: '2026-07',
      categories: [{ category: 'Transport', avg12: 5000, median12: 4800, avgAll: 3000, budget: 7000, avg12VsBudgetPct: -28.6, activeMonths12: 12 },
        { category: 'Miscellaneous', avg12: 12000, median12: 6000, avgAll: 12800, budget: 10000, avg12VsBudgetPct: 20.0, activeMonths12: 12 }],
      investment: null,
    };
    const { container } = render(<CategoryAverages data={data} />);
    expect(container.textContent).toMatch(/spiky/);                       // its hover text is scanned too
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('salary card, current month while behind', async () => {
    global.fetch = vi.fn(() => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({
      month: CUR, current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000, left: 35500,
      kept: 55500, keptPct: 55.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31, commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000, everydaySpent: 5500, overCommitments: [{ category: 'Utilities', amount: 600 }], flexibleLeft: 35500,
      perDay: 1365.38, typicalMonth: 19000, projectedLeft: 19564.52, lastEntry: `${CUR}-05`, behindDays: 8, behind: true,
    }) }));
    const { container } = render(<PrivacyProvider><SalaryCard month={CUR} /></PrivacyProvider>);
    await screen.findByText(/As of 5/);
    expect(onScreen(container)).not.toMatch(RETIRED);
  });
});

describe('plain language on every tab (13.2)', () => {
  beforeEach(() => {
    window.localStorage.clear();
    // The trend chart sizes itself with ResizeObserver, which jsdom lacks.
    globalThis.ResizeObserver ??= class { observe() {} unobserve() {} disconnect() {} };
  });
  afterEach(() => vi.restoreAllMocks());

  const SALARY = {
    month: CUR, current: true, currency: 'INR', salary: 100000, spent: 44500, invested: 20000, left: 35500,
    kept: 55500, keptPct: 55.5, savingsTargetPct: 20, daysLeft: 26, daysInMonth: 31, commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000,
    everydaySpent: 5500, flexibleLeft: 35500, paidFromSetAsides: 4000, paidFromItems: [{ id: 3, name: 'Phone', amount: 4000 }], perDay: 1365.38, typicalMonth: 19000, projectedLeft: 19564.52, lastEntry: `${CUR}-05`, behindDays: 8, behind: true,
  };
  const INSIGHTS = [
    { type: 'BUDGET_BREACH', severity: 'alert', title: 'Eat Out/Order is heading over its ₹9,500 budget (₹2,100 so far, on pace for ₹11,200)', figures: { category: 'Eat Out/Order' } },
    { type: 'DRIFT', severity: 'warn', title: 'Shopping & Salon is running 30% above your 12-month average ₹4,100', figures: { category: 'Shopping & Salon' } },
    { type: 'SUBSCRIPTION_CREEP', severity: 'warn', title: 'Recurring merchant spend rose to ₹1,400 (was ~₹900/mo across 3 recurring merchants)', figures: {} },
    { type: 'SAVINGS_GAP', severity: 'warn', title: 'Over the last 6 months you kept 14.5% of your salary (investments included); your target is 20%.', figures: {} },
  ];
  const apiRoutes = () => ({
    '/api/salary/month': SALARY,
    '/api/advisor/insights': INSIGHTS,
    '/api/advisor/health': { savings: { profileComplete: true, actualSavingsRatePct: 14.5, windowMonths: 6, targetSavingsRatePct: 20,
      benchmarkRatePct: 20, emergencyFundMonths: 3.1, incomeUsed: 100000, avgMonthlyExpense: 85500, essentialAvgMonthly: 10000 },
      spending: { from: '2025-12', to: '2026-05', essentialTotal: 60000, discretionaryTotal: 30500, byCategory: [
        { category: 'Home', nature: 'essential', total: 60000 }, { category: 'Home', nature: 'discretionary', total: 30500 }] } },
    '/api/summary/budget-vs-actual': BVA,
    '/api/summary/by-category': { month: CUR, totalSpent: 2100, items: [{ category: 'Eat Out/Order', total: 2100, pctOfTotal: 100 }] },
    '/api/summary/trend': { points: [{ month: '2026-05', totalSpent: 30500, totalInvested: 20000 }, { month: CUR, totalSpent: 2100, totalInvested: 0 }] },
    '/api/summary/category-averages': { window12: { from: '2025-07', to: '2026-06', months: 12 }, windowAll: { from: '2025-03', to: '2026-06', months: 16 },
      excludedPartialMonth: CUR, categories: [], investment: null },
    '/api/review/groups': [
      { category: 'Eat Out/Order', subcategory: 'Cafe/Coffee', needsChoice: false, count: 3, names: [
        { label: 'filter coffee', lastDate: `${CUR}-04`, lastAmount: 37, entries: [{ id: 'a', version: 0 }, { id: 'b', version: 0 }] },
        { label: 'airport snack', lastDate: `${CUR}-03`, lastAmount: 90, entries: [{ id: 'c', version: 0 }] }] },
      { category: 'Eat Out/Order', subcategory: null, needsChoice: true, count: 1, names: [
        { label: 'mango lassi', lastDate: `${CUR}-02`, lastAmount: 60, entries: [{ id: 'd', version: 0 }] }] }],
    '/api/splits/queue': { items: [] },
    '/api/taxonomy': { 'Eat Out/Order': ['Cafe/Coffee', 'Restaurant'] },
    '/api/ledger': { page: 0, size: 50, hasMore: false, count: 0, totalSpent: 0, totalInvested: 0, lines: [] },
    '/api/months': ['2026-05', CUR],
    '/api/salary': { month: CUR, currency: 'INR', salary: 100000, since: '2025-03' },
    '/api/budgets': { month: CUR, currency: 'INR', commitmentsSet: true, commitmentsTotal: 2500, everydayTotal: 9500, items: [
      { category: 'Eat Out/Order', goalType: 'cap', budget: 9500, since: '2025-03', typical: 6240, suggested: 6500, commitment: false },
      { category: 'Bills', goalType: 'cap', budget: 2500, since: '2025-03', typical: 2100, suggested: 2500, commitment: true }] },
    '/api/plan': { month: CUR, currency: 'INR', salary: 100000, commitmentsSet: true, commitments: 52000, setAsides: 7000,
                   flexible: 41000, flexiblePerDay: 1322.58, keeps: 27000, keepsPct: 27, savingsTargetPct: 20,
                   everydayBudgets: 44000, everydayOver: 3000 },
    '/api/set-asides': { month: CUR, currency: 'INR', monthlyTotal: 7000, suggestion: { monthly: 6500, months: 12 }, items: [
      { id: 3, name: 'Phone', monthlyAmount: 4000, target: 60000, since: '2026-04', closedFrom: null, saved: 36000, paid: 0, balance: 36000 },
      { id: 4, name: 'Trip', monthlyAmount: 3000, target: null, since: '2026-01', closedFrom: '2026-11', saved: 29000, paid: 25000, balance: 4000 }] },
    '/api/profile': { birthYear: 1994, savingsTargetPct: 20, liquidSavings: null, version: 0 },
  });
  const api = () => routeFetch(apiRoutes());

  it('Home', async () => {
    global.fetch = api();
    const { container } = render(<PrivacyProvider><Home onGo={() => {}} onAdd={() => {}} onNothingSince={() => {}} /></PrivacyProvider>);
    await screen.findByText('Needs attention');
    await screen.findByText(/left for 26 days/);
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  const WEEK = { start: '2026-12-14', end: '2026-12-20', lastEntry: '2026-12-19', everythingIn: false, spent: 7450, overCommitments: [{ category: 'Utilities', amount: 600 }], allowed: 9300, compared: true,
    above: { category: 'Eat Out/Order', spent: 4000, usual: 2100, amount: 1900 },
    headingOver: [{ category: 'Bills', budget: 3500, commitment: true }] };
  const WRAP_UP = { month: '2026-05', lastEntry: '2026-05-28', everythingIn: false, notRecorded: ['Bills', 'Rent'],
    kept: { pct: 28.5, investedPct: 20, unspentPct: 8.5, targetPct: 20, overspent: null }, flexibleLeft: 3200, compared: true,
    different: [{ category: 'Transport', amount: 2300 }, { category: 'Groceries', amount: -1400 }],
    setAsides: [{ id: 1, name: 'Phone', added: 2500, paid: 0, balance: 17500 }], overBudget: ['Transport'] };

  it("the week's check-in and the month's wrap-up on Home, with the salary shown and hidden (13.4 part D)", async () => {
    const cards = [{ week: WEEK, wrapUp: null, backupDaysAgo: 5 }, { week: { ...WEEK, everythingIn: true, above: null, headingOver: [] } },
      { week: null, wrapUp: WRAP_UP, backupDaysAgo: null },
      { wrapUp: { ...WRAP_UP, flexibleLeft: -900, different: [], kept: { ...WRAP_UP.kept, unspentPct: -3.5 } } },
      { wrapUp: { ...WRAP_UP, everythingIn: true, notRecorded: [], kept: { ...WRAP_UP.kept, overspent: 1000 } } }];
    for (const hidden of ['0', '1']) {
      window.localStorage.setItem('eip.salaryHidden', hidden);
      for (const card of cards) {
        global.fetch = routeFetch({ ...apiRoutes(), '/api/check-in': card });
        const { container, unmount } = render(<PrivacyProvider><Home onGo={() => {}} onAdd={() => {}} onNothingSince={() => {}} /></PrivacyProvider>);
        const row = await screen.findByRole('region', { name: /Your week|wrapped up/ });
        fireEvent.click(within(row).getByRole('button', { name: 'Check' }));
        await screen.findByRole('button', { name: 'Done' });
        expect(onScreen(container)).not.toMatch(RETIRED);
        unmount();
      }
    }
  });

  it('a past month in Insights, with its wrap-up', async () => {
    global.fetch = routeFetch({ ...apiRoutes(), '/api/wrap-up': WRAP_UP, '/api/salary/month': { ...SALARY, month: '2026-05', current: false } });
    const { container } = render(<PrivacyProvider>
      <Insights months={['2026-05', CUR]} month="2026-05" onMonth={() => {}} />
    </PrivacyProvider>);
    await screen.findByText('May, wrapped up');
    await screen.findByText('What to watch');
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('Activity, with the review section open', async () => {
    global.fetch = api();
    const { container } = render(<Activity />);
    fireEvent.click(await screen.findByRole('button', { name: /To review/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Show Eat Out/Order → Cafe/Coffee' }));
    await screen.findByLabelText('Change all to');
    fireEvent.click(screen.getByRole('button', { name: 'Accept all suggestions' }));
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('Plan', async () => {
    global.fetch = api();
    const { container } = render(<PrivacyProvider><Plan /></PrivacyProvider>);
    const buttons = await waitFor(() => { const b = screen.getAllByRole('button', { name: /^Edit/ }); expect(b).toHaveLength(4); return b; });
    await screen.findByRole('status');                // this month's plan, its everyday warning included
    await screen.findByText(/Your big months added/);   // set-asides
    await screen.findByText(/Closed from/);
    expect(onScreen(container)).not.toMatch(RETIRED);
    buttons.forEach((b) => fireEvent.click(b));         // and every form open
    await screen.findAllByText(/Typical month/);
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('Insights, what to watch included', async () => {
    global.fetch = api();
    const { container } = render(<PrivacyProvider>
      <Insights months={['2026-05', CUR]} month={CUR} onMonth={() => {}} />
    </PrivacyProvider>);
    await screen.findByText('What to watch');
    await screen.findByText('Recurring spending');
    await screen.findByText(/Savings rate/);
    fireEvent.click(screen.getByRole('button', { name: 'How these are worked out' }));
    await screen.findByText(/A category in both/);
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('the afford check, paid partly from a set-aside, with Why? open', async () => {
    global.fetch = routeFetch({ ...apiRoutes(), 'POST /api/advisor/check': {
      band: 'STRETCH', amount: 20000, category: 'Shopping & Salon', salary: 100000, commitments: 52000, setAsides: 7000,
      flexible: 41000, everydaySpent: 12400, overCommitments: [{ category: 'Utilities', amount: 600 }], roomBefore: 28600, roomAfter: 12600, daysLeft: 26, perDayAfter: 484.62,
      setAside: { id: 4, name: 'Trip', balance: 4000 }, fromSetAside: 4000, rest: 16000, coveredBySetAside: false, couldCover: null, categoryBudget: 12500,
      categoryActual: 3100, categoryRoom: 9400, similarMonths: 3, similarTotal: 21500, affordableNextMonth: true,
      note: 'Affordable, but tight and it pushes Shopping & Salon past its budget.' } });
    const { container } = render(<PrivacyProvider><AffordCheck /></PrivacyProvider>);
    fireEvent.change(await screen.findByLabelText('Pay from'), { target: { value: '4' } });
    fireEvent.change(screen.getByLabelText(/amount/i), { target: { value: '20000' } });
    fireEvent.click(screen.getByRole('button', { name: /^check$/i }));
    fireEvent.click(await screen.findByRole('button', { name: 'Why?' }));
    await screen.findByText('From your Trip set-aside');
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  const USUALS = [{ label: 'filter coffee', amount: 37, category: 'Eat Out/Order', subcategory: null }];
  const SPLIT = { id: 'e1', version: 0, app: true, date: `${CUR}-01`, amount: 150, txnType: 'expense', category: 'Eat Out/Order',
    subcategory: null, merchant: null, description: 'filter coffee (37) + club sandwich (113)', setAsideId: 9, setAsideName: 'Trip',
    items: [{ id: 1, label: 'filter coffee', amount: 37, subcategory: null }, { id: 2, label: 'club sandwich', amount: 113, subcategory: null }] };

  it('the add form, everything open', async () => {
    global.fetch = routeFetch({ ...apiRoutes(), '/api/entries/usuals': USUALS });
    const { container } = render(<AddTransaction />);
    fireEvent.click(await screen.findByRole('button', { name: 'Filter coffee ₹37' }));
    fireEvent.click(screen.getByRole('button', { name: /^More/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Another day' }));
    await screen.findByLabelText('Pay from');
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it('changing an entry with a split and a closed set-aside, and asking before it is deleted', async () => {
    global.fetch = api();
    const { container } = render(<AddTransaction entry={SPLIT} />);
    fireEvent.click(await screen.findByRole('button', { name: /^More/ }));
    await screen.findByText(/Split into 2 items/);
    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(onScreen(container)).not.toMatch(RETIRED);
  });

  it("the Mac out of reach, with entries waiting (13.4 part B)", () => {
    const TECHNICAL = /offline|sync|queue|server|network|outbox|cache/i;
    const items = [{ body: { id: 'a', amount: 37, date: `${CUR}-05`, category: 'Eat Out/Order', description: 'filter coffee' } },
      { body: { id: 'b', amount: 120, date: `${CUR}-06`, category: 'Transport', description: null }, problem: 'amount must be greater than 0' }];
    for (const mobile of [true, false]) {
      for (const canAdd of [true, false]) {
        const { container, unmount } = render(<CantReach items={items} mobile={mobile} canAdd={canAdd} onAdd={() => {}} onRemove={() => {}} onRetry={() => {}} />);
        fireEvent.click(screen.getByRole('button', { name: 'Remove Filter coffee' }));
        expect(onScreen(container)).not.toMatch(RETIRED);
        expect(onScreen(container)).not.toMatch(TECHNICAL);
        unmount();
      }
    }
    const { container } = render(<WaitingList items={[]} onRemove={() => {}} />);
    expect(onScreen(container)).not.toMatch(TECHNICAL);
  });

  it('Activity, with an imported line paid from a set-aside open', async () => {
    global.fetch = routeFetch({ ...apiRoutes(), '/api/ledger': { page: 0, size: 50, hasMore: false, count: 1, totalSpent: 900,
      totalInvested: 0, dayTotals: { [`${CUR}-05`]: 900 }, lines: [{ id: 't9', txnId: 't9', date: `${CUR}-05`, label: 'phone case',
      amount: 900, txnType: 'expense', category: 'Shopping & Salon', subcategory: null, merchant: null, splitItem: false,
      entry: null, setAsideId: 3, setAsideName: 'Phone', itemId: null, app: false }] },
      '/api/transactions/t9': { id: 't9', version: 0, app: false, date: `${CUR}-05`, amount: 900, txnType: 'expense',
        category: 'Shopping & Salon', subcategory: null, merchant: null, description: 'phone case', items: [], setAsideId: 3, setAsideName: 'Phone' } });
    const { container } = render(<Activity />);
    fireEvent.click(await screen.findByRole('button', { name: /phone case/i }));
    await screen.findByText(/came from your spreadsheet/);
    await screen.findByText('from Phone');
    expect(onScreen(container)).not.toMatch(RETIRED);
  });
});
