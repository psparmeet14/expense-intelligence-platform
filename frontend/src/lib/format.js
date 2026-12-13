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

const DAY_NAMES = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

/** '2026-12-06' → 'Sun, 6 Dec 2026'. Built by hand: locale formats differ by runtime (Node's en-IN adds a comma before the year). */
export function fmtDayLong(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return `${DAY_NAMES[new Date(y, m - 1, d).getDay()]}, ${d} ${MONTH_NAMES[m]} ${y}`;
}

/** '2026-12-05' → 'Sat, 5 Dec' — fmtDayLong without the year. */
export function fmtDayShort(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return `${DAY_NAMES[new Date(y, m - 1, d).getDay()]}, ${d} ${MONTH_NAMES[m]}`;
}

/** True when the given YYYY-MM is the current calendar month (partial data). */
/**
 * The month the Overview opens on. Scaffold: the latest month in the list.
 */
export function defaultMonth(months, today = new Date()) {
  return months[months.length - 1];
}

export function isCurrentMonth(ym) {
  const now = new Date();
  const cur = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
  return ym === cur;
}
