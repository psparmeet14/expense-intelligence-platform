import { describe, expect, test } from 'vitest';
import { render, screen } from '@testing-library/react';
import SubcategorySelect from './SubcategorySelect.jsx';

// The spec's minimum FE test: the dropdown offers ONLY the row category's valid
// children (mirroring the server's 422 invariant), and a childless category (Rent)
// renders no select at all.
const TAXONOMY = {
  Bills: ['Financial Charges', 'Insurance', 'Loan/EMI', 'Other', 'Subscriptions'],
  Groceries: ['Local/Kirana', 'Meat/Dairy', 'Other', 'Quick-commerce', 'Supermarket'],
  Rent: [],
};

describe('SubcategorySelect', () => {
  test('offers exactly the category’s valid children — nothing from other categories', () => {
    render(<SubcategorySelect category="Bills" taxonomy={TAXONOMY} value={null} onChange={() => {}} />);

    const options = screen.getAllByRole('option').map((o) => o.textContent);
    // the enabled choices are exactly Bills' children (plus the disabled placeholder)
    expect(options).toEqual(['choose…', ...TAXONOMY.Bills]);
    // and nothing leaked from another category
    expect(options).not.toContain('Supermarket');
    expect(options).not.toContain('Meat/Dairy');
  });

  test('category with no children renders no select (subcategory stays null)', () => {
    render(<SubcategorySelect category="Rent" taxonomy={TAXONOMY} value={null} onChange={() => {}} />);

    expect(screen.queryByRole('combobox')).toBeNull();
    expect(screen.getByText('—')).toBeTruthy();
  });

  test('unknown category (not in taxonomy) also renders no select', () => {
    render(<SubcategorySelect category="Mystery" taxonomy={TAXONOMY} value={null} onChange={() => {}} />);

    expect(screen.queryByRole('combobox')).toBeNull();
  });
});
