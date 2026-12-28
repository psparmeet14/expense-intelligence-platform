import { describe, it, expect, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import BudgetVsActual from './BudgetVsActual.jsx';

// Invented figures. The server decides what needs attention, and the order (SummaryServiceTest).
const item = (o) => ({ category: 'Eat Out/Order', budget: 9500, actual: 7200, delta: 2300, pctUsed: 75.8, goalType: 'cap',
  status: 'UNDER', projectedActual: 7200, projectedPctUsed: 75.8, projectedStatus: 'UNDER', commitment: false, attention: null, ...o });
const RENT = item({ category: 'Rent', budget: 23000, actual: 0, delta: 23000, projectedActual: 0, commitment: true });
const INVESTMENT = item({ category: 'Investment', goalType: 'target', budget: 25000, actual: 25000, delta: 0, status: 'MET', projectedActual: 25000, commitment: true });
const DATA = { month: '2026-11', currency: 'INR', partialMonth: false, daysElapsed: 30, daysInMonth: 30, behind: false,
  commitments: { total: 50000, paid: 27000 },
  items: [item({ category: 'Utilities', budget: 2000, actual: 2600, delta: -600, status: 'OVER', projectedActual: 2600, commitment: true, attention: 'OVER' }),
    INVESTMENT, item(), RENT] };

const show = (data = {}, onSelectRow = () => {}) => render(<BudgetVsActual month="2026-11" data={{ ...DATA, ...data }} onSelectRow={onSelectRow} />);
/** Each line, as read: "Utilities Over by ₹600 ₹2,600 of ₹2,000". */
const lines = () => screen.getAllByRole('listitem').map((li) => li.textContent);
const fill = (name) => screen.getByRole('button', { name }).querySelector('span[style*="width"]').style;

describe('BudgetVsActual', () => {
  it('problems first, then the everyday ones, quietly; commitments are one row, paid of the total', () => {
    show();
    expect(lines()).toEqual(['UtilitiesOver by ₹600₹2,600 of ₹2,000', 'Eat Out/Order₹7,200 of ₹9,500']);
    expect(screen.getByRole('button', { name: /^Commitments/ }).textContent).toMatch(/₹27,000 of ₹50,000 paid$/);   // as the server counts it
    expect(fill(/^Utilities/).background).toBe('var(--over)');
    expect(fill(/^Eat Out/).background).toBe('var(--spent)');
    expect(parseFloat(fill(/^Eat Out/).width)).toBeCloseTo((7200 / 9500) * 100, 3);                                  // a full bar is the whole budget
    expect(fill(/^Utilities/).width).toBe('100%');
  });

  it('the commitments row opens to all of them, the one that went over included, and closes', () => {
    show();
    const row = screen.getByRole('button', { name: /^Commitments/ });
    fireEvent.click(row);
    expect(row.getAttribute('aria-expanded')).toBe('true');
    expect(lines().slice(2)).toEqual(['UtilitiesOver by ₹600₹2,600 of ₹2,000', 'Investment₹25,000 of ₹25,000', 'Rent₹0 of ₹23,000']);
    fireEvent.click(row);
    expect(lines()).toHaveLength(2);
  });

  it('heading over is amber and says where to; what is on track gets no label and no forecast', () => {
    show({ partialMonth: true, daysElapsed: 15, items: [
      item({ category: 'Transport', budget: 5000, actual: 3100, projectedActual: 6200, projectedStatus: 'OVER', attention: 'HEADING_OVER' }),
      item({ projectedActual: 9100 })] });
    expect(lines()).toEqual(['TransportHeading over₹3,100 of ₹5,000At this pace, about ₹6,200 by month-end.', 'Eat Out/Order₹7,200 of ₹9,500']);
    expect(fill(/^Transport/).background).toBe('var(--heading)');
    expect(screen.getByText(/^Day 15 of 30\./)).toBeTruthy();
  });

  it('an investment missed in a finished month is with the problems; one not made yet is not', () => {
    const missed = { ...INVESTMENT, actual: 20000, delta: -5000, status: 'SHORT', projectedActual: 20000 };
    const { unmount } = show({ items: [{ ...missed, attention: 'SHORT' }, item()] });
    expect(lines()[0]).toBe('InvestmentShort by ₹5,000₹20,000 of ₹25,000');
    unmount();
    show({ partialMonth: true, items: [item(), missed] });
    expect(lines()).toEqual(['Eat Out/Order₹7,200 of ₹9,500']);
  });

  it('by how much never reads as ₹0', () => {
    show({ items: [item({ actual: 9500.4, delta: -0.4, status: 'OVER', attention: 'OVER' })] });
    expect(screen.getByText('Over by ₹1')).toBeTruthy();
  });

  it('tapping a line opens its transactions, inside the commitments too', () => {
    const onSelectRow = vi.fn();
    show({}, onSelectRow);
    fireEvent.click(screen.getByRole('button', { name: /^Eat Out/ }));
    expect(onSelectRow).toHaveBeenLastCalledWith('Eat Out/Order', 'cap');
    fireEvent.click(screen.getByRole('button', { name: /^Commitments/ }));
    expect(onSelectRow).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: /^Investment/ }));
    expect(onSelectRow).toHaveBeenLastCalledWith('Investment', 'target');
  });

  it('without commitments there is no row for them', () => {
    show({ commitments: null, items: [item()] });
    expect(screen.queryByText(/Commitments/)).toBeNull();
  });

  it('says how much set-asides paid in a category, which its bar leaves out (Phase 13.3 review)', () => {
    show({ items: [item({ category: 'Shopping & Salon', budget: 12000, actual: 3900, fromSetAsides: 17000 }), item({ fromSetAsides: 0 })] });
    const [salon, eatOut] = screen.getAllByRole('listitem');
    expect(within(salon).getByText('₹17,000 paid from set-asides not counted')).toBeTruthy();
    expect(eatOut.textContent).not.toMatch(/set-asides/);
  });
});
