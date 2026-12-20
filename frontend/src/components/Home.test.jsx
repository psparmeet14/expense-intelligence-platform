import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, within } from '@testing-library/react';
import Home from './Home.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';
import { currentMonth } from '../lib/format.js';

// All amounts invented.
const MONTH = currentMonth();
const SALARY = { month: MONTH, current: true, salary: 100000, spent: 42000, invested: 20000, left: 38000,
  commitmentsSet: true, commitments: 52000, setAsides: 7000, flexible: 41000, everydaySpent: 9800,
  flexibleLeft: 31200, perDay: 1200, daysLeft: 26, daysInMonth: 31, typicalMonth: 19000, projectedLeft: 9000, behind: false };
const insight = (type, severity, title, category) => ({ type, severity, title, figures: category ? { category } : {} });
const FIVE = [
  insight('BUDGET_BREACH', 'alert', 'Eat Out/Order is heading over its ₹9,500 budget', 'Eat Out/Order'),
  insight('BUDGET_BREACH', 'alert', 'Transport is heading over its ₹6,000 budget', 'Transport'),
  insight('SAVINGS_GAP', 'warn', 'Over the last 6 months you kept 14.5% of your salary'),
  insight('DRIFT', 'warn', 'Shopping & Salon is running 30% above your 12-month average ₹4,100', 'Shopping & Salon'),
  insight('SUBSCRIPTION_CREEP', 'warn', 'Recurring merchant spend rose'),
];

function api({ salary = SALARY, insights = [] } = {}) {
  return routeFetch({
    '/api/salary/month': salary,
    '/api/advisor/insights': insights,
    '/api/summary/budget-vs-actual': { month: MONTH, partialMonth: true, behind: false, items: [] },
    '/api/taxonomy': { Groceries: [] },
  });
}

const renderHome = (props = {}) => render(<PrivacyProvider><Home onGo={vi.fn()} {...props} /></PrivacyProvider>);

describe('Home', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('safe to spend: a day, what is left for how many days, and the month-end line', async () => {
    global.fetch = api();
    renderHome();

    expect(await screen.findByText('₹1,200 a day')).toBeTruthy();
    expect(screen.getByText('₹31,200 left for 26 days')).toBeTruthy();   // the server's flexible money left
    expect(screen.getByText('From ₹41,000 of flexible money, after commitments and set-asides')).toBeTruthy();
    expect(screen.queryByText(/set aside for Rent/)).toBeNull();          // commitments count in full now
    expect(screen.getByText(/usual pace/).textContent).toMatch(/with about ₹9,000 of flexible money left\./);
    expect(String(global.fetch.mock.calls.find(([u]) => String(u).includes('/api/salary/month'))[0]))
      .toContain(`month=${MONTH}`);
  });

  it("asks the server for its current month instead of naming one from the browser's clock", async () => {
    // Review fix: the server's clock decides the current month (UTC on the demo). Just after
    // midnight on the 1st in India the browser is a month ahead, and Home asked for a month the
    // server didn't treat as current, so it showed "Set your monthly commitments".
    global.fetch = api();
    renderHome();
    await screen.findByText('₹1,200 a day');
    const urls = global.fetch.mock.calls.map(([u]) => String(u));
    expect(urls.find((u) => u.includes('/api/salary/month'))).not.toMatch(/month=/);
    expect(urls.find((u) => u.includes('/api/summary/budget-vs-actual'))).not.toMatch(/month=/);
  });

  it('behind: the figures are said to be as of the last entry', async () => {
    global.fetch = api({ salary: { ...SALARY, behind: true, lastEntry: `${MONTH}-05`, daysLeft: 28, perDay: 1114.29 } });
    renderHome();
    expect(await screen.findByText(/^As of 5 \w+: ₹31,200 left for 28 days$/)).toBeTruthy();
  });

  it('overspent: says nothing is left, and by how much', async () => {
    global.fetch = api({ salary: { ...SALARY, flexibleLeft: -2500, perDay: -96.15, projectedLeft: -9000 } });
    renderHome();
    expect(await screen.findByText('Nothing left to spend')).toBeTruthy();
    expect(screen.getByText('₹2,500 over, with 26 days to go')).toBeTruthy();
  });

  it('until the commitments are set it asks for them, with no figure, and the button goes to Plan', async () => {
    const onGo = vi.fn();
    global.fetch = api({ salary: { ...SALARY, commitmentsSet: false, flexible: null, everydaySpent: null,
                                   flexibleLeft: null, perDay: null, projectedLeft: null } });
    renderHome({ onGo });
    fireEvent.click(await screen.findByRole('button', { name: 'Set commitments' }));
    expect(screen.getByText("Set your monthly commitments to see what's safe to spend.")).toBeTruthy();
    expect(screen.queryByText(/a day$/)).toBeNull();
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

    expect(await screen.findByText('₹ •••••• a day')).toBeTruthy();
    expect(screen.queryByText(/31,200|41,000/)).toBeNull();
    expect(screen.queryByText(/usual pace/)).toBeNull();
    expect(screen.queryByRole('img')).toBeNull();                       // the bar's proportions reveal the salary
    const needs = screen.getByRole('region', { name: 'Needs attention' });
    expect(within(needs).getByText('Hidden with your salary')).toBeTruthy();   // the savings item
    expect(within(needs).queryByText(/14.5%/)).toBeNull();
    expect(within(needs).getByText(/Eat Out\/Order is heading over/)).toBeTruthy();
  });

  it('needs attention: the first three in server order, then See all', async () => {
    const onGo = vi.fn();
    global.fetch = api({ insights: FIVE });
    renderHome({ onGo });

    const section = await screen.findByRole('region', { name: 'Needs attention' });
    const items = [...section.querySelectorAll('li')].map((li) => li.textContent);
    expect(items).toHaveLength(3);
    expect(items[0]).toMatch(/^Eat Out\/Order/);
    expect(items[1]).toMatch(/^Transport/);
    expect(items[2]).toMatch(/^Over the last 6 months/);

    fireEvent.click(screen.getByRole('button', { name: 'See all (5)' }));
    expect(onGo).toHaveBeenCalledWith('insights');
  });

  it("a category item opens that category's transactions; others open Insights", async () => {
    const onGo = vi.fn();
    global.fetch = api({ insights: FIVE });
    renderHome({ onGo });

    fireEvent.click(await screen.findByRole('button', { name: /Over the last 6 months/ }));
    expect(onGo).toHaveBeenCalledWith('insights');

    fireEvent.click(screen.getByRole('button', { name: /Transport is heading over/ }));
    expect(await screen.findByRole('dialog', { name: /Transactions for Transport/ })).toBeTruthy();
  });

  it('nothing flagged: says every category is on track', async () => {
    global.fetch = api({ insights: [] });
    renderHome();
    expect(await screen.findByText('Nothing needs attention — every category is on track.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /See all/ })).toBeNull();
  });
});
