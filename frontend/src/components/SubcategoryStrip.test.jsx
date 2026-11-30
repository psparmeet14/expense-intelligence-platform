import { describe, expect, test, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import SubcategoryStrip from './SubcategoryStrip.jsx';

const ITEMS = [
  { subcategory: 'Restaurant', total: 900, txnCount: 7, pctOfCategory: 72.9 },
  { subcategory: 'Snacks/Beverages', total: 234, txnCount: 5, pctOfCategory: 19.0 },
  { subcategory: null, total: 100, txnCount: 1, pctOfCategory: 8.1 },
];

describe('SubcategoryStrip', () => {
  test('renders one bar per bucket, "(uncategorized)" for the null bucket, endpoint order kept', () => {
    render(<SubcategoryStrip items={ITEMS} selected={undefined} onSelect={() => {}} />);

    const labels = screen.getAllByRole('button').map((b) => b.textContent);
    expect(labels[0]).toContain('Restaurant');
    expect(labels[1]).toContain('Snacks/Beverages');
    expect(labels[2]).toContain('(uncategorized)');   // null bucket rendered, last
  });

  test('click reports the bucket value — null for "(uncategorized)"', () => {
    const onSelect = vi.fn();
    render(<SubcategoryStrip items={ITEMS} selected={undefined} onSelect={onSelect} />);

    const buttons = screen.getAllByRole('button');
    fireEvent.click(buttons[0]);
    expect(onSelect).toHaveBeenLastCalledWith('Restaurant');
    fireEvent.click(buttons[2]);
    expect(onSelect).toHaveBeenLastCalledWith(null);
  });

  test('selected bar shows the clear affordance', () => {
    render(<SubcategoryStrip items={ITEMS} selected="Restaurant" onSelect={() => {}} />);

    expect(screen.getAllByRole('button')[0].textContent).toContain('clear');
  });

  test('renders nothing when empty or when the only bucket is "(uncategorized)" (Rent)', () => {
    const { container, rerender } = render(
      <SubcategoryStrip items={[]} selected={undefined} onSelect={() => {}} />);
    expect(container.innerHTML).toBe('');

    rerender(<SubcategoryStrip
        items={[{ subcategory: null, total: 15000, txnCount: 1, pctOfCategory: 100 }]}
        selected={undefined} onSelect={() => {}} />);
    expect(container.innerHTML).toBe('');
  });
});
