// The client's ONLY math: locale formatting (spec §1 — raw numbers over the wire).
const inr = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  maximumFractionDigits: 0,
});

export const fmtINR = (n) => inr.format(n);

/** By how much something is over. Rounded up: ₹0.40 over must not read as "over by ₹0". */
export const fmtOver = (n) => fmtINR(Math.ceil(Number(n)));

const inrExact = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 0, maximumFractionDigits: 2 });

/** One entry's amount, paise included (₹1,234.5); the dashboard's whole-rupee fmtINR would hide them. */
export const fmtMoney = (n) => inrExact.format(n);

export const capitalize = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s);

const MONTH_NAMES = ['', 'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** '2026-05' → 'May 2026' */
export function monthLabel(ym) {
  const [y, m] = ym.split('-').map(Number);
  return `${MONTH_NAMES[m]} ${y}`;
}

const MONTH_NAMES_FULL = ['', 'January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October',
  'November', 'December'];

/** '2026-11' → 'November' */
export const monthName = (ym) => MONTH_NAMES_FULL[Number(ym.slice(5, 7))];

/** '2026-12' → '2027-01' */
export function nextMonth(ym) {
  const [y, m] = ym.split('-').map(Number);
  return m === 12 ? `${y + 1}-01` : `${y}-${String(m + 1).padStart(2, '0')}`;
}

/** '2027-01' → '2026-12' */
export function previousMonth(ym) {
  const [y, m] = ym.split('-').map(Number);
  return m === 1 ? `${y - 1}-12` : `${y}-${String(m - 1).padStart(2, '0')}`;
}

/** '14 to 20 December', or '28 December to 3 January' when it crosses a month end. */
export function weekRange(start, end) {
  const day = (iso) => Number(iso.slice(8, 10));
  const from = monthName(start) === monthName(end) ? day(start) : `${day(start)} ${monthName(start)}`;
  return `${from} to ${day(end)} ${monthName(end)}`;
}

/** ['Rent', 'Bills', 'Home'] → 'Rent, Bills and Home' */
export const listOf = (words) => (words.length < 2 ? words.join('') : `${words.slice(0, -1).join(', ')} and ${words[words.length - 1]}`);

/** [{ category: 'Home', amount: 2500 }] → 'Home went ₹2,500 above its commitment.' */
export function aboveCommitments(items) {
  const parts = items.map((o, i) => `${o.category}${i === 0 ? ' went' : ''} ${fmtINR(Number(o.amount))}`);
  return `${listOf(parts)} above ${items.length === 1 ? 'its commitment' : 'their commitments'}.`;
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
const ymOf = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;

/**
 * The month the Overview opens on: the current month (the server always lists it), else the
 * latest month up to today — never a later month that only has pre-filled entries — else the
 * first on the list. `months` is ascending YYYY-MM.
 */
export function defaultMonth(months, today = new Date()) {
  const cur = ymOf(today);
  const upToNow = months.filter((m) => m <= cur);
  return upToNow.length ? upToNow[upToNow.length - 1] : months[0];
}

/**
 * The device's own date as YYYY-MM-DD, `daysAgo` days back. Not toISOString, which is UTC: in
 * India that is still yesterday until 5:30 am.
 */
export function localDay(daysAgo = 0, now = new Date()) {
  const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - daysAgo);
  return `${ymOf(d)}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Whether a YYYY-MM-DD date falls in the YYYY-MM month (e.g. the last entry vs the month shown). */
export function inMonth(day, ym) {
  return !!day && day.slice(0, 7) === ym;
}

/** The browser's current month as YYYY-MM. Home asks the server instead, whose clock decides. */
export function currentMonth(today = new Date()) {
  return ymOf(today);
}

export function isCurrentMonth(ym) {
  return ym === ymOf(new Date());
}
