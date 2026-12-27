import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import SplitReview from './SplitReview.jsx';

const TAXONOMY = { 'Eat Out/Order': ['Cafe/Coffee', 'Restaurant', 'Snacks/Beverages'], Rent: [] };

// One proposal that failed the sum gate: 30 + 29 = 59 vs parent 60 (₹1 remaining).
const QUEUE = {
  count: 1,
  items: [{
    txnId: 'aaaaaaaa-0000-0000-0000-000000000001',
    version: 4,
    date: '2026-06-03',
    amount: 60.0,
    category: 'Eat Out/Order',
    description: 'lunch (30) + tea (29)',
    proposedItems: [
      { label: 'lunch', amount: 30.0, subcategory: 'Restaurant' },
      { label: 'tea', amount: 29.0, subcategory: null },
    ],
  }],
};

beforeEach(() => {
  global.fetch = vi.fn((url) => {
    const u = String(url);
    if (u.includes('/api/splits/queue')) return Promise.resolve({ ok: true, json: () => Promise.resolve(QUEUE) });
    if (u.includes('/api/taxonomy')) return Promise.resolve({ ok: true, json: () => Promise.resolve(TAXONOMY) });
    // the PATCH
    return Promise.resolve({ ok: true, json: () => Promise.resolve({ txnId: QUEUE.items[0].txnId, version: 5, splitStatus: 'HUMAN_CONFIRMED' }) });
  });
});

afterEach(() => { vi.restoreAllMocks(); });

describe('SplitReview', () => {
  test('off-balance proposal shows the remaining amount and disables Confirm', async () => {
    render(<SplitReview />);
    await waitFor(() => expect(screen.getByText(/Proposed line-item splits — 1/)).toBeTruthy());

    expect(screen.getByLabelText('remaining balance').textContent).toMatch(/₹1(\.00)?\s*remaining/);
    expect(screen.getByRole('button', { name: /confirm split/i }).disabled).toBe(true);
  });

  test('editing an amount to exact balance enables Confirm, and the PATCH carries the edited items', async () => {
    render(<SplitReview />);
    await waitFor(() => expect(screen.getByLabelText('Item 2 amount')).toBeTruthy());

    fireEvent.change(screen.getByLabelText('Item 2 amount'), { target: { value: '30' } });   // 30+30 = 60

    expect(screen.getByLabelText('remaining balance').textContent).toMatch(/balanced/);
    const confirm = screen.getByRole('button', { name: /confirm split/i });
    expect(confirm.disabled).toBe(false);

    fireEvent.click(confirm);
    await waitFor(() => expect(screen.queryByText(/Proposed line-item splits/)).toBeNull());

    const patchCall = global.fetch.mock.calls.find(([u, opts]) => String(u).includes('/split') && opts?.method === 'PATCH');
    expect(patchCall).toBeTruthy();
    const body = JSON.parse(patchCall[1].body);
    expect(body.action).toBe('CONFIRM');
    expect(body.version).toBe(4);
    expect(body.items).toEqual([
      { label: 'lunch', amount: 30, subcategory: 'Restaurant' },
      { label: 'tea', amount: 30, subcategory: null },
    ]);
  });

  test('over-allocation flips the chip to "over" and keeps Confirm disabled', async () => {
    render(<SplitReview />);
    await waitFor(() => expect(screen.getByLabelText('Item 2 amount')).toBeTruthy());

    fireEvent.change(screen.getByLabelText('Item 2 amount'), { target: { value: '40' } });   // 30+40 = 70 > 60

    expect(screen.getByLabelText('remaining balance').textContent).toMatch(/over/);
    expect(screen.getByRole('button', { name: /confirm split/i }).disabled).toBe(true);
  });

  test('reject sends REJECT with no items', async () => {
    render(<SplitReview />);
    await waitFor(() => expect(screen.getByRole('button', { name: /don't split/i })).toBeTruthy());

    fireEvent.click(screen.getByRole('button', { name: /don't split/i }));
    await waitFor(() => expect(screen.queryByText(/Proposed line-item splits/)).toBeNull());

    const patchCall = global.fetch.mock.calls.find(([u, opts]) => String(u).includes('/split') && opts?.method === 'PATCH');
    const body = JSON.parse(patchCall[1].body);
    expect(body.action).toBe('REJECT');
    expect(body.items).toBeNull();
  });
});
