import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import Activity from './Activity.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const ROW = (id) => ({ id, version: 0, txnDate: '2026-12-04', amount: 120, category: 'Groceries', subcategory: null,
  merchant: null, description: `item ${id}`, confidence: 0.6, source: 'LLM' });

function api(review, splits) {
  return routeFetch({
    '/api/review/queue': { items: review },
    '/api/splits/queue': { items: splits },
    '/api/taxonomy': { Groceries: [] },
    '/api/ledger': { page: 0, size: 50, hasMore: false, count: 0, totalSpent: 0, totalInvested: 0, lines: [] },
    '/api/months': ['2026-12'],
  });
}

describe('Activity', () => {
  afterEach(() => vi.restoreAllMocks());

  it('shows what waits for review as one collapsed row with the count of both queues', async () => {
    global.fetch = api([ROW('a'), ROW('b')], [{ txnId: 'c' }]);
    render(<Activity />);

    const toggle = await screen.findByRole('button', { name: /To review \(3\)/ });
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByText(/Pending categorizations/)).toBeNull();
  });

  it('opens in place, and re-reads the count when closed', async () => {
    global.fetch = api([ROW('a')], []);
    render(<Activity />);
    const reviewCalls = () => global.fetch.mock.calls.filter(([u]) => String(u).includes('/api/review/queue')).length;

    fireEvent.click(await screen.findByRole('button', { name: /To review \(1\)/ }));
    expect(await screen.findByText(/Pending categorizations/)).toBeTruthy();

    const before = reviewCalls();
    fireEvent.click(screen.getByRole('button', { name: /To review/ }));
    expect(screen.queryByText(/Pending categorizations/)).toBeNull();
    await screen.findByRole('button', { name: /To review \(1\)/ });
    expect(reviewCalls()).toBeGreaterThan(before);
  });
});
