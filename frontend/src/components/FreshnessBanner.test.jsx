import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import FreshnessBanner from './FreshnessBanner.jsx';

const BEHIND = { partialMonth: true, behind: true, lastEntry: '2026-12-05', behindDays: 8 };

describe('FreshnessBanner', () => {
  it('says how old the last entry is and that the figures are as of that day', () => {
    render(<FreshnessBanner data={BEHIND} onAdd={() => {}} />);

    expect(screen.getByRole('status').textContent)
      .toBe("Last entry Sat, 5 Dec — 8 days ago. This month's figures are as of that day.Add an expense");
  });

  it('Add an expense hands off to the add view', () => {
    const onAdd = vi.fn();
    render(<FreshnessBanner data={BEHIND} onAdd={onAdd} />);

    fireEvent.click(screen.getByRole('button', { name: 'Add an expense' }));
    expect(onAdd).toHaveBeenCalled();
  });

  it('the demo (no onAdd) gets the notice without the button', () => {
    render(<FreshnessBanner data={BEHIND} />);

    expect(screen.getByRole('status')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
  });

  it('nothing when the data is current, or for a past month', () => {
    const { container, rerender } = render(<FreshnessBanner data={{ ...BEHIND, behind: false, behindDays: 1 }} />);
    expect(container.innerHTML).toBe('');

    rerender(<FreshnessBanner data={{ ...BEHIND, partialMonth: false }} />);
    expect(container.innerHTML).toBe('');

    rerender(<FreshnessBanner data={null} />);
    expect(container.innerHTML).toBe('');
  });
});
