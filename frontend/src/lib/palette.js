// Category → color, design-derived oklch hues mapped onto the real categories.
const PALETTE = {
  'Bills': 'oklch(0.62 0.10 255)',
  'Shopping & Salon': 'oklch(0.64 0.12 352)',
  'Home': 'oklch(0.66 0.10 200)',
  'Rent': 'oklch(0.62 0.11 300)',
  'Groceries': 'oklch(0.64 0.10 150)',
  'Eat Out/Order': 'oklch(0.66 0.11 42)',
  'Transport': 'oklch(0.68 0.11 78)',
  'Miscellaneous': 'oklch(0.62 0.11 322)',
  'Utilities': 'oklch(0.66 0.10 128)',
  'Health/Fitness': 'oklch(0.64 0.12 18)',
};

const FALLBACK = 'oklch(0.6 0.03 260)';

export const categoryColor = (category) => PALETTE[category] ?? FALLBACK;
