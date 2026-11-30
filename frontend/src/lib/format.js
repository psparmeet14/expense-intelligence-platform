// The client's ONLY math: locale formatting (spec §1 — raw numbers over the wire).
const inr = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  maximumFractionDigits: 0,
});

export const fmtINR = (n) => inr.format(n);

const MONTH_NAMES = ['', 'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** '2026-05' → 'May 2026' */
export function monthLabel(ym) {
  const [y, m] = ym.split('-').map(Number);
  return `${MONTH_NAMES[m]} ${y}`;
}

/** '2026-06-03' → '3 Jun' (local-constructed so there's no timezone shift). */
export function fmtDayMonth(iso) {
  const [, m, d] = iso.split('-').map(Number);
  return `${d} ${MONTH_NAMES[m]}`;
}

/** True when the given YYYY-MM is the current calendar month (partial data). */
export function isCurrentMonth(ym) {
  const now = new Date();
  const cur = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
  return ym === cur;
}
