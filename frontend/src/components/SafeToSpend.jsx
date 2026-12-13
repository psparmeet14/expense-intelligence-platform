import { fmtDayMonth, fmtINR, inMonth, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import { SalaryBar } from './SalaryCard.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.16 25)';
const GREEN = 'oklch(0.48 0.12 150)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '14px 16px' };
const eyebrow = { fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' };
const smallBtn = {
  padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)',
};

/**
 * Home's headline: what's safe to spend a day for the rest of the month, from /api/salary/month
 * for the current month, as the server sends it. Phase 13.3: on flexible money — `perDay` is
 * `flexibleLeft` ÷ `daysLeft` after commitments and set-asides, counted in full — and until the
 * commitments are set it asks for them instead of showing a figure. `onSetSalary` opens Plan.
 */
export default function SafeToSpend({ data, onSetSalary }) {
  const { salaryHidden } = usePrivacy();
  if (!data) return null;

  if (data.salary == null || !data.commitmentsSet) {
    const [ask, button] = data.salary == null
      ? ["Set your salary to see what's safe to spend.", 'Set salary']
      : ["Set your monthly commitments to see what's safe to spend.", 'Set commitments'];
    return (
      <section aria-label="Safe to spend today" style={{ ...card, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <div style={{ fontSize: 14 }}>{ask}</div>
        {onSetSalary && <button type="button" onClick={onSetSalary} style={smallBtn}>{button}</button>}
      </section>
    );
  }

  const left = Number(data.flexibleLeft);
  const projected = data.projectedLeft == null ? null : Number(data.projectedLeft);
  const asOf = data.behind && inMonth(data.lastEntry, data.month) ? `As of ${fmtDayMonth(data.lastEntry)}: ` : '';
  const monthName = monthLabel(data.month).split(' ')[0];
  const days = `${data.daysLeft} ${data.daysLeft === 1 ? 'day' : 'days'}`;

  return (
    <section aria-label="Safe to spend today" style={card}>
      <div style={eyebrow}>Safe to spend today</div>
      {salaryHidden ? (
        <>
          <div style={{ fontSize: 28, fontWeight: 700, marginTop: 2, letterSpacing: '-0.01em' }}>{MASK} a day</div>
          <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>Hidden with your salary</div>
        </>
      ) : left < 0 ? (
        <>
          <div style={{ fontSize: 24, fontWeight: 700, marginTop: 4, color: RED }}>Nothing left to spend</div>
          <div style={{ fontSize: 13.5, color: MUTED, marginTop: 2 }}>{asOf}{fmtINR(-left)} over, with {days} to go</div>
        </>
      ) : (
        <>
          <div style={{ fontSize: 28, fontWeight: 700, marginTop: 2, letterSpacing: '-0.01em' }}>{fmtINR(Number(data.perDay))} a day</div>
          <div style={{ fontSize: 13.5, color: 'oklch(0.4 0.01 260)', marginTop: 2 }}>{asOf}{fmtINR(left)} left for {days}</div>
        </>
      )}

      {!salaryHidden && (
        <>
          <SalaryBar data={data} height={8} margin="10px 0 6px" />
          <div style={{ fontSize: 12.5, color: MUTED }}>
            From {fmtINR(Number(data.flexible))} of flexible money, after commitments and set-asides
          </div>
          {projected != null && (
            <div style={{ fontSize: 13, marginTop: 4, color: projected >= 0 ? 'oklch(0.34 0.01 260)' : RED }}
                 title={`A usual everyday month: ${fmtINR(Number(data.typicalMonth))} (each category's typical month over your last 6 full months, commitments left out)`}>
              At your usual pace you'll end {monthName} {projected >= 0
                ? <>with about <strong style={{ color: GREEN }}>{fmtINR(projected)}</strong> of flexible money left.</>
                : <>about <strong>{fmtINR(-projected)}</strong> short.</>}
            </div>
          )}
        </>
      )}
    </section>
  );
}
