import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import AffordCheck from './AffordCheck.jsx';
import { PrivacyProvider } from '../lib/privacy.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const TAXONOMY = { 'Shopping & Salon': ['Apparel'], Groceries: ['Supermarket'] };
// The spec's invented example: ₹8,000 headphones against ₹28,600 left for 26 days.
const VERDICT = { band: 'COMFORTABLE', amount: 8000, category: null, salary: 100000, commitments: 52000,
  setAsides: 7000, flexible: 41000, everydaySpent: 12400, roomBefore: 28600, roomAfter: 20600, daysLeft: 26,
  perDayAfter: 792.31, setAside: null, fromSetAside: 0, rest: 8000, coveredBySetAside: false, couldCover: null, categoryBudget: null,
  categoryActual: null, categoryRoom: null, similarMonths: 0, similarTotal: 0, affordableNextMonth: true,
  note: 'Comfortable — this fits within what\'s left to spend this month.' };
const PHONE = { id: 3, name: 'Phone', monthlyAmount: 4000, target: 60000, since: '2026-04', closedFrom: null,
                saved: 36000, paid: 0, balance: 36000 };
const SET_ASIDES = { month: '2026-12', currency: 'INR', items: [PHONE], monthlyTotal: 4000, suggestion: null };

const renderCheck = () => render(<PrivacyProvider><AffordCheck /></PrivacyProvider>);

async function check(amount) {
  fireEvent.change(screen.getByLabelText(/amount/i), { target: { value: String(amount) } });
  fireEvent.click(screen.getByRole('button', { name: /^check$/i }));
  return screen.findByLabelText('verdict');
}

describe('AffordCheck', () => {
  beforeEach(() => window.localStorage.clear());
  afterEach(() => vi.restoreAllMocks());

  it('shows the verdict from the server band, with one line of why in place', async () => {
    // The server says POSTPONE; even if narration later said "yes", the chip must show Postpone.
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      'POST /api/advisor/check': { ...VERDICT, band: 'POSTPONE', amount: 43600, rest: 43600, roomAfter: -15000, perDayAfter: -576.92 } });
    renderCheck();

    expect((await check(43600)).textContent).toBe('Postpone');
    expect(screen.getByText("₹15,000 more than what's left this month")).toBeTruthy();
    expect(screen.queryByText(/Flexible money/)).toBeNull();   // the breakdown waits behind Why?
  });

  it('the one line of why is what is safe a day after it', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, 'POST /api/advisor/check': VERDICT });
    renderCheck();
    await check(8000);
    expect(screen.getByText('after it, ₹792 a day for 26 days')).toBeTruthy();
  });

  it('Why? opens salary − commitments − set-asides = flexible money, then the room, then after it', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, 'POST /api/advisor/check': VERDICT });
    renderCheck();
    await check(8000);

    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    const rows = ['Salary', '− Commitments', '− Set-asides', '= Flexible money', '− Everyday spending so far',
                  '= Left this month', '− This purchase', '= After it'];
    rows.forEach((r) => expect(screen.getByText(r)).toBeTruthy());
    expect(screen.getByText('₹41,000')).toBeTruthy();
    expect(screen.getByText('₹20,600')).toBeTruthy();
    expect(screen.getByText('− This purchase').parentElement.textContent).toContain('₹8,000');   // the server's rest
    expect(screen.queryByText(/Savings target/)).toBeNull();          // the plan carries the target now
    expect(screen.getByText(/this fits within what's left/)).toBeTruthy();
    expect(screen.getByRole('button', { name: /explain in words/i })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Hide why' }));
    expect(screen.queryByText('= Flexible money')).toBeNull();
  });

  it('Why? lists what went above a commitment on its own line', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      'POST /api/advisor/check': { ...VERDICT, overCommitments: [{ category: 'Home', amount: 2500 }] } });
    renderCheck();
    await check(500);
    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    expect(screen.getByText('− Everyday spending so far').parentElement.textContent).toContain('₹12,400');
    expect(screen.getByText('− Home, above its commitment').parentElement.textContent).toContain('₹2,500');
  });

  it('pays from a chosen set-aside, which covers it', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, '/api/set-asides': SET_ASIDES,
      'POST /api/advisor/check': { ...VERDICT, amount: 31000, setAside: { id: 3, name: 'Phone', balance: 36000 },
                                   fromSetAside: 31000, rest: 0, coveredBySetAside: true, roomAfter: 28600, perDayAfter: 1100 } });
    renderCheck();
    fireEvent.change(await screen.findByLabelText('Pay from'), { target: { value: '3' } });
    await check(31000);

    const sent = JSON.parse(global.fetch.mock.calls.find(([u, o]) => o?.method === 'POST' && String(u).includes('/check'))[1].body);
    expect(sent).toEqual({ amount: 31000, category: null, setAsideId: 3 });
    expect(screen.getByText('Your Phone set-aside (₹36,000) covers it.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    expect(screen.getByText('From your Phone set-aside')).toBeTruthy();
  });

  it('offers a set-aside that could cover it when the month has too little room', async () => {
    let n = 0;
    global.fetch = vi.fn((url, opts) => {
      const path = String(url).replace('http://localhost:8080', '');
      const ok = (b) => Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(b) });
      if (path === '/api/taxonomy') return ok(TAXONOMY);
      if (path === '/api/set-asides') return ok(SET_ASIDES);
      if (opts?.method === 'POST') {
        n += 1;
        return ok(n === 1
          ? { ...VERDICT, band: 'POSTPONE', amount: 32000, rest: 32000, roomAfter: -3400, couldCover: { id: 3, name: 'Phone', balance: 36000 } }
          : { ...VERDICT, amount: 32000, setAside: { id: 3, name: 'Phone', balance: 36000 }, fromSetAside: 32000, rest: 0,
              coveredBySetAside: true, roomAfter: 28600 });
      }
      return ok({});
    });
    renderCheck();
    await screen.findByLabelText('Pay from');
    await check(32000);

    expect(screen.getByText('Your Phone set-aside (₹36,000) could cover it.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Pay from Phone' }));
    await waitFor(() => expect(screen.getByLabelText('verdict').textContent).toBe('Comfortable'));
    expect(screen.getByLabelText('Pay from').value).toBe('3');
  });

  it('hides Pay from until a set-aside has money in it', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      '/api/set-asides': { ...SET_ASIDES, items: [{ ...PHONE, balance: 0 }] } });
    renderCheck();
    await screen.findByLabelText(/amount/i);
    await waitFor(() => expect(global.fetch.mock.calls.some(([u]) => String(u).includes('/api/set-asides'))).toBe(true));
    expect(screen.queryByLabelText('Pay from')).toBeNull();
  });

  it('until the plan is set up it says where to do it, and offers no breakdown', async () => {
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY,
      'POST /api/advisor/check': { ...VERDICT, band: 'PROFILE_INCOMPLETE', salary: null, flexible: null, roomBefore: null,
                                   roomAfter: null, perDayAfter: null } });
    renderCheck();

    expect((await check(500)).textContent).toBe('Not set up');
    expect(screen.getByText('Set your salary and monthly commitments on Plan to get a verdict.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Why?' })).toBeNull();
  });

  it('masks salary-derived figures when salary is hidden, keeps commitments and spending', async () => {
    window.localStorage.setItem('eip.salaryHidden', '1');
    global.fetch = routeFetch({ '/api/taxonomy': TAXONOMY, 'POST /api/advisor/check': VERDICT });
    renderCheck();
    await check(8000);

    expect(screen.getByText(/after it,/).textContent).toBe('after it, ₹ •••••• a day for 26 days');
    fireEvent.click(screen.getByRole('button', { name: 'Why?' }));
    const text = screen.getByRole('region', { name: 'Can I afford it?' }).textContent;
    expect(text).not.toMatch(/1,00,000|41,000|28,600|20,600|792/);
    expect(screen.getByText('₹52,000')).toBeTruthy();                   // commitments aren't salary
    expect(screen.getByText('₹12,400')).toBeTruthy();                   // nor is spending
  });
});
