import { afterEach, describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import AskQuery from './AskQuery.jsx';

afterEach(() => { vi.restoreAllMocks(); });

describe('AskQuery', () => {
  test('submits a question, renders the answer, and reveals the tool trace on demand', async () => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: true,
      json: () => Promise.resolve({
        answer: 'In July 2026, you spent ₹426 on Groceries.',
        toolsUsed: [{ tool: 'category_breakdown', params: { month: '2026-07' } }],
      }),
    }));

    render(<AskQuery />);
    fireEvent.change(screen.getByLabelText('Question'), { target: { value: 'groceries in july 2026?' } });
    fireEvent.click(screen.getByRole('button', { name: /^ask$/i }));

    await waitFor(() => expect(screen.getByText(/₹426 on Groceries/)).toBeTruthy());

    // the tool trace is collapsed until the user expands "how I got this"
    expect(screen.queryByText(/category_breakdown/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: /how i got this/i }));
    expect(screen.getByText('category_breakdown(month=2026-07)')).toBeTruthy();
  });

  test('the example questions ask about the last full month', () => {
    vi.useFakeTimers({ now: new Date(2027, 0, 5), toFake: ['Date'] });
    try {
      render(<AskQuery />);
      const examples = screen.getAllByRole('button').map((b) => b.textContent).filter((t) => t.endsWith('?'));
      expect(examples).toHaveLength(3);
      examples.forEach((t) => expect(t).toMatch(/ in December 2026\?$/));
    } finally {
      vi.useRealTimers();
    }
  });

  test("a 503 surfaces the server's explanation, not a raw status", async () => {
    global.fetch = vi.fn(() => Promise.resolve({
      ok: false, status: 503, statusText: 'Service Unavailable',
      json: () => Promise.resolve({ detail: 'The AI service is unavailable right now — please try again later.' }),
    }));

    render(<AskQuery />);
    fireEvent.change(screen.getByLabelText('Question'), { target: { value: 'anything' } });
    fireEvent.click(screen.getByRole('button', { name: /^ask$/i }));

    await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/AI service is unavailable/i));
  });
});
