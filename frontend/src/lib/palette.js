// Category → its colour in theme.css.
const NAMES = {
  'Bills': 'bills', 'Shopping & Salon': 'shopping', 'Home': 'home', 'Rent': 'rent', 'Groceries': 'groceries', 'Eat Out/Order': 'eating-out',
  'Transport': 'transport', 'Miscellaneous': 'miscellaneous', 'Utilities': 'utilities', 'Health/Fitness': 'health',
};

export const categoryColor = (category) => `var(--cat-${NAMES[category] ?? 'other'})`;
