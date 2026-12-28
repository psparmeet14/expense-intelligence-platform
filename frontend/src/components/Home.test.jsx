import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, within } from '@testing-library/react';
import Home from './Home.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';
import { currentMonth, monthName } from '../lib/format.js';

// All amounts invented.
const MONTH = currentMonth();
const SALARY = { month: MONTH, current: true, salary: 100000, spent: 42000, invested: 20000, left: 38000,
  commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000, everydaySpent: 9800,
  flexibleLeft: 31200, perDay: 1200, daysLeft: 26, daysInMonth: 31, typicalMonth: 19000, projectedLeft: 9000, behind: false };
const insight = (type, severity, title, figures = {}) => ({ type, severity, title, figures });
const WEEK = { start: '2026-12-14', end: '2026-12-20', lastEntry: '2026-12-20', everythingIn: true, spent: 7450, allowed: 9300, compared: true, above: null, headingOver: [] };
const FIVE = [
  insight('BUDGET_BREACH', 'alert', 'Eat Out/Order is heading over its ₹9,500 budget', { category: 'Eat Out/Order', budget: 9500, actual: 9940.4, projected: 12300, over: 440.4 }),
  insight('BUDGET_BREACH', 'alert', 'Transport is heading over its ₹6,000 budget', { category: 'Transport', budget: 6000, actual: 4355, projected: 6000.2 }),
  insight('SAVINGS_GAP', 'warn', 'Over the last 6 months you kept 14.5% of your salary'),
  insight('DRIFT', 'warn', 'Shopping & Salon is running 30% above your 12-month average ₹4,100', { category: 'Shopping & Salon', actual: 5330, avg12: 4100, driftPct: 30 }),
  insight('SUBSCRIPTION_CREEP', 'warn', 'Recurring merchant spend rose'),
];

function api({ salary = SALARY, insights = [], checkIn = {} } = {}) {
  return routeFetch({
    '/api/salary/month': salary,
    '/api/advisor/insights': insights,
    '/api/summary/budget-vs-actual': { month: MONTH, partialMonth: true, behind: false, items: [] },
    '/api/taxonomy': { Groceries: [] },
    '/api/check-in': checkIn,
  });
}

const safe = () => screen.findByRole('region', { name: 'Safe to spend today' });
const renderHome = (props = {}) => render(<PrivacyProvider><Home onGo={vi.fn()} {...props} /></PrivacyProvider>);

describe('Home', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('the number comes first: safe today, then what is left for how many days', async () => {
    global.fetch = api({ insights: FIVE, checkIn: { week: WEEK } });
    const { container } = renderHome();
    await screen.findByText('Your week is ready');
    const card = await safe();
    expect(card.textContent).toMatch(/^Safe to spend today₹1,200₹31,200 left for 26 days/);   // the server's flexible money left
    const order = [...container.querySelectorAll('section')].map((s) => s.getAttribute('aria-label'));
    expect(order).toEqual(['Safe to spend today', 'Your week · 14 to 20 December', 'Needs attention', 'Can I afford it?']);
  });

  /** The bar's parts, and what they come to on screen. */
  const parts = (card) => [...within(card).getByRole('img').children].map((d) => parseFloat(d.style.width));

  it("the bar is the flexible money: its parts add up to it, and the last is the number's own", async () => {
    global.fetch = api();
    renderHome();
    const card = await safe();
    expect(within(card).getByRole('img').getAttribute('aria-label')).toBe('Flexible money, ₹41,000: everyday spent ₹9,800, left ₹31,200');
    expect(card.textContent).toMatch(/Everyday spent ₹9,800Left ₹31,200$/);
    expect(parts(card)[0]).toBeCloseTo((9800 / 41000) * 100, 3);
    expect(parts(card).reduce((a, b) => a + b)).toBeCloseTo(100, 3);
  });

  it('what went above commitments has its own part of the bar', async () => {
    global.fetch = api({ salary: { ...SALARY, overCommitments: [{ category: 'Bills', amount: 600 }, { category: 'Home', amount: 1900 }], flexibleLeft: 28700 } });
    renderHome();
    const card = await safe();
    expect(card.textContent).toMatch(/Everyday spent ₹9,800Above a commitment ₹2,500Left ₹28,700$/);
    expect(parts(card)).toHaveLength(3);
    expect(parts(card).reduce((a, b) => a + b)).toBeCloseTo(100, 3);
  });

  it('the usual pace is mentioned only when the month would end short', async () => {
    global.fetch = api();
    const { unmount } = renderHome();
    await safe();
    expect(screen.queryByText(/usual pace/)).toBeNull();
    unmount();

    global.fetch = api({ salary: { ...SALARY, projectedLeft: -1500 } });
    renderHome();
    expect((await screen.findByText(/usual pace/)).textContent).toBe(`At your usual pace you'll end ${monthName(MONTH)} about ₹1,500 short.`);
  });

  it("asks the server for its current month instead of naming one from the browser's clock", async () => {
    // Review fix: the server's clock decides the current month (UTC on the demo). Just after
    // midnight on the 1st in India the browser is a month ahead, and Home asked for a month the
    // server didn't treat as current, so it showed "Set your monthly commitments".
    global.fetch = api();
    renderHome();
    await screen.findByText('₹1,200');
    const urls = global.fetch.mock.calls.map(([u]) => String(u));
    expect(urls.find((u) => u.includes('/api/salary/month'))).not.toMatch(/month=/);
    expect(urls.find((u) => u.includes('/api/summary/budget-vs-actual'))).not.toMatch(/month=/);
  });

  it('behind: the figures are said to be as of the last entry', async () => {
    global.fetch = api({ salary: { ...SALARY, behind: true, lastEntry: `${MONTH}-05`, daysLeft: 28, perDay: 1114.29 } });
    renderHome();
    expect(await screen.findByText(/^₹31,200 left for 28 days, as of 5 \w+$/)).toBeTruthy();
  });

  it('overspent: says nothing is left, and by how much', async () => {
    global.fetch = api({ salary: { ...SALARY, everydaySpent: 43500, flexibleLeft: -2500, perDay: -96.15, projectedLeft: -9000 } });
    renderHome();
    expect(await screen.findByText('Nothing left to spend')).toBeTruthy();
    expect(screen.getByText('₹2,500 over, with 26 days to go')).toBeTruthy();
    const card = await safe();
    expect(parts(card)).toHaveLength(1);                                  // full, with nothing left to draw
    expect(card.textContent).not.toMatch(/Left/);
  });

  it('until the commitments are set it asks for them, with no figure, and the button goes to Plan', async () => {
    const onGo = vi.fn();
    global.fetch = api({ salary: { ...SALARY, commitmentsSet: false, flexible: null, everydaySpent: null,
                                   flexibleLeft: null, perDay: null, projectedLeft: null } });
    renderHome({ onGo });
    fireEvent.click(await screen.findByRole('button', { name: 'Set commitments' }));
    expect(screen.getByText("Set your monthly commitments to see what's safe to spend.")).toBeTruthy();
    expect((await safe()).textContent).not.toMatch(/₹/);
    expect(onGo).toHaveBeenCalledWith('plan');
  });

  it('without a salary it asks for one, and Set salary goes to Plan', async () => {
    const onGo = vi.fn();
    global.fetch = api({ salary: { month: MONTH, current: true, salary: null, spent: 42000, invested: 20000 } });
    renderHome({ onGo });
    fireEvent.click(await screen.findByRole('button', { name: 'Set salary' }));
    expect(screen.getByText("Set your salary to see what's safe to spend.")).toBeTruthy();
    expect(onGo).toHaveBeenCalledWith('plan');
  });

  it('hidden salary masks safe to spend and the savings item, not the spending items', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = api({ insights: FIVE });
    renderHome();

    expect(await screen.findByText('₹ ••••••')).toBeTruthy();
    expect((await safe()).outerHTML).not.toMatch(/31,200|41,000|9,800/);     // hover text and labels included
    expect(screen.queryByText(/usual pace/)).toBeNull();
    expect(screen.queryByRole('img')).toBeNull();                       // the bar's proportions reveal the salary
    const needs = await screen.findByRole('region', { name: 'Needs attention' });
    expect(within(needs).getByText('Hidden with your salary')).toBeTruthy();   // the savings item
    expect(needs.textContent).not.toMatch(/14.5%|target/);
    expect(needs.textContent).toMatch(/Eat Out\/Order Over by ₹441/);
  });

  it('needs attention: the first three in server order, then See all', async () => {
    const onGo = vi.fn();
    global.fetch = api({ insights: FIVE });
    renderHome({ onGo });

    const section = await screen.findByRole('region', { name: 'Needs attention' });
    const items = [...section.querySelectorAll('li')].map((li) => li.textContent);
    expect(items).toHaveLength(3);
    // Over already, or heading there: a label and one line. Never "over by ₹0", or heading for the budget itself.
    expect(items[0]).toBe('Eat Out/Order Over by ₹441₹9,940 of ₹9,500. At this pace, about ₹12,300 by month-end.›');
    expect(items[1]).toBe('Transport Heading over₹4,355 of ₹6,000. At this pace, about ₹6,001 by month-end.›');
    expect(items[2]).toMatch(/^Savings Below your targetOver the last 6 months/);

    fireEvent.click(screen.getByRole('button', { name: 'See all (5)' }));
    expect(onGo).toHaveBeenCalledWith('insights');
  });

  it('a commitment that went over has no pace, and other items say what they are', async () => {
    global.fetch = api({ insights: [
      insight('BUDGET_BREACH', 'alert', 'Bills is over its ₹3,000 commitment', { category: 'Bills', budget: 3000, actual: 3600, projected: 3600, over: 600 }),
      FIVE[3], FIVE[4]] });
    renderHome();
    const section = await screen.findByRole('region', { name: 'Needs attention' });
    expect([...section.querySelectorAll('li')].map((li) => li.textContent)).toEqual([
      'Bills Over by ₹600₹3,600 of ₹3,000.›',
      'Shopping & Salon Above your average₹5,330 so far. Your average month is ₹4,100.›',
      'Recurring spending Gone upRecurring merchant spend rose›']);
  });

  it('"Can I afford it?" is one row on a phone, and keeps what was typed when closed or when the screen changes', async () => {
    global.fetch = api();
    const home = (mobile) => <PrivacyProvider><Home onGo={vi.fn()} mobile={mobile} /></PrivacyProvider>;
    const { rerender } = render(home(true));
    const row = await screen.findByRole('button', { name: /Can I afford it/ });
    expect(row.getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByLabelText('Amount (₹)')).toBeNull();
    fireEvent.click(row);
    fireEvent.change(screen.getByLabelText('Amount (₹)'), { target: { value: '2600' } });
    fireEvent.click(row);
    expect(screen.queryByLabelText('Amount (₹)')).toBeNull();

    rerender(home(false));                                                 // a tablet, turned: always open there
    expect(screen.getByLabelText('Amount (₹)').value).toBe('2600');
    expect(screen.queryByRole('button', { name: /Can I afford it/ })).toBeNull();
  });

  it("a category item opens that category's transactions; others open Insights", async () => {
    const onGo = vi.fn();
    global.fetch = api({ insights: FIVE });
    renderHome({ onGo });

    fireEvent.click(await screen.findByRole('button', { name: /Over the last 6 months/ }));
    expect(onGo).toHaveBeenCalledWith('insights');

    fireEvent.click(screen.getByRole('button', { name: /Transport Heading over/ }));
    expect(await screen.findByRole('dialog', { name: /Transactions for Transport/ })).toBeTruthy();
  });

  it('nothing flagged: says every category is on track', async () => {
    global.fetch = api({ insights: [] });
    renderHome();
    expect(await screen.findByText('Nothing needs attention — every category is on track.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /See all/ })).toBeNull();
  });
});
