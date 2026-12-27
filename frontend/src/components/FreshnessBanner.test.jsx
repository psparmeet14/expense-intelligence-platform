import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import FreshnessBanner from './FreshnessBanner.jsx';

const BEHIND = { month: '2026-12', partialMonth: true, behind: true, lastEntry: '2026-12-05', behindDays: 8 };

describe('FreshnessBanner', () => {
  it('says up to which day it is logged and that the figures are as of that day', () => {
    render(<FreshnessBanner month="2026-12" data={BEHIND} onAdd={() => {}} />);

    expect(screen.getByRole('status').textContent)
      .toBe("Logged up to Sat, 5 Dec — 8 days ago. This month's figures are as of that day.Add an expense");
  });

  it('last expense in an earlier month: says nothing is logged this month yet', () => {
    render(<FreshnessBanner month="2026-12" data={{ ...BEHIND, lastEntry: '2026-11-28', behindDays: 5 }} />);

    expect(screen.getByRole('status').textContent)
      .toBe('Logged up to Sat, 28 Nov — 5 days ago. Nothing logged this month yet.');
  });

  it("not while another month's data is still on screen (switching months)", () => {
    const { container } = render(<FreshnessBanner month="2026-11" data={BEHIND} />);
    expect(container.innerHTML).toBe('');
  });

  it('Add an expense hands off to the add view', () => {
    const onAdd = vi.fn();
    render(<FreshnessBanner month="2026-12" data={BEHIND} onAdd={onAdd} />);

    fireEvent.click(screen.getByRole('button', { name: 'Add an expense' }));
    expect(onAdd).toHaveBeenCalled();
  });

  it('Nothing since: one tap says nothing is missing; a failure is shown', async () => {
    const onNothingSince = vi.fn().mockRejectedValueOnce(new Error('no connection')).mockResolvedValueOnce();
    render(<FreshnessBanner month="2026-12" data={BEHIND} onNothingSince={onNothingSince} />);
    const button = screen.getByRole('button', { name: 'Nothing since' });

    fireEvent.click(button);
    expect((await screen.findByRole('alert')).textContent).toBe('no connection');
    await waitFor(() => expect(button.disabled).toBe(false));
    fireEvent.click(button);
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull());
    expect(onNothingSince).toHaveBeenCalledTimes(2);
  });

  it('the demo (no actions) gets the notice without the buttons', () => {
    render(<FreshnessBanner month="2026-12" data={BEHIND} />);

    expect(screen.getByRole('status')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
  });

  it('nothing when the data is current, or for a past month', () => {
    const { container, rerender } = render(<FreshnessBanner month="2026-12" data={{ ...BEHIND, behind: false, behindDays: 1 }} />);
    expect(container.innerHTML).toBe('');

    rerender(<FreshnessBanner month="2026-12" data={{ ...BEHIND, partialMonth: false }} />);
    expect(container.innerHTML).toBe('');

    rerender(<FreshnessBanner month="2026-12" data={null} />);
    expect(container.innerHTML).toBe('');
  });
});
