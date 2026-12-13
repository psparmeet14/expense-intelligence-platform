import { describe, it, expect, vi, afterEach, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import PlanSummary from './PlanSummary.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

// The spec's invented example.
const PLAN = { month: '2026-12', currency: 'INR', salary: 100000, commitmentsSet: true, commitments: 52000,
               setAsides: 7000, flexible: 41000, flexiblePerDay: 1322.58, keeps: 27000, keepsPct: 27.0,
               savingsTargetPct: 20, everydayBudgets: 44000, everydayOver: 3000 };

const show = (plan) => {
  global.fetch = routeFetch({ '/api/plan': plan });
  return render(<PrivacyProvider><PlanSummary /></PrivacyProvider>);
};

describe('PlanSummary', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('adds the month up to flexible money, checks what it keeps, and warns when everyday budgets overshoot', async () => {
    show(PLAN);
    const plan = await screen.findByRole('region', { name: "This month's plan" });

    expect(plan.textContent).toMatch(/Salary ₹1,00,000 − commitments ₹52,000 − set-asides ₹7,000 = ₹41,000 flexible/);
    expect(plan.textContent).toMatch(/about ₹1,323 a day/);
    expect(plan.textContent).toMatch(/keeps at least ₹27,000 \(investment \+ set-asides\), 27% of your salary\. Your target is 20%\./);
    expect(screen.getByRole('status').textContent)
      .toBe('Your everyday budgets add up to ₹44,000, ₹3,000 more than your flexible money.');
  });

  it('says so when the plan keeps less than the target, and has no warning when the budgets fit', async () => {
    show({ ...PLAN, keeps: 15000, keepsPct: 15.0, everydayBudgets: 30500, everydayOver: null });
    expect((await screen.findByText(/That's under your 20% target/))).toBeTruthy();
    expect(screen.queryByRole('status')).toBeNull();
  });

  it('masks the salary-derived figures when salary is hidden', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    show(PLAN);
    const plan = await screen.findByRole('region', { name: "This month's plan" });
    const text = plan.textContent;

    expect(text).toMatch(/Salary ₹ •••••• − commitments ₹52,000 − set-asides ₹7,000 = ₹ •••••• flexible/);
    expect(text).not.toMatch(/1,00,000|41,000|1,323|27%|3,000 more/);
    expect(text).toMatch(/keeps at least ₹27,000/);
    expect(screen.getByRole('status').textContent).toBe('Your everyday budgets add up to ₹44,000, more than your flexible money.');
  });

  it('asks for the commitments until they are set', async () => {
    show({ ...PLAN, commitmentsSet: false });
    expect(await screen.findByText(/Set your monthly commitments below/)).toBeTruthy();
    expect(screen.queryByText(/flexible$/)).toBeNull();
  });

  it('asks for the salary first', async () => {
    show({ ...PLAN, salary: null, flexible: null, flexiblePerDay: null, keepsPct: null, everydayOver: null });
    expect(await screen.findByText(/Set your salary below/)).toBeTruthy();
  });
});
