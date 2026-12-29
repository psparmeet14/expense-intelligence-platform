import { fmtDayMonth, fmtINR, inMonth, monthName } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import Bar from './Bar.jsx';
import { MUTED, RED, caption, card, plainButton, small } from '../lib/ui.js';

const box = { ...card, padding: '14px 16px', background: 'var(--main-card)' };
const number = { fontSize: 32, fontWeight: 700, lineHeight: 1.2, marginTop: 2, letterSpacing: '-0.02em' };

/**
 * Home's headline: what's safe to spend a day for the rest of the month, from /api/salary/month
 * for the current month, as the server sends it. Phase 13.3: on flexible money — `perDay` is
 * `flexibleLeft` ÷ `daysLeft` after commitments and set-asides, counted in full — and until the
 * commitments are set it asks for them instead of showing a figure. `onSetSalary` opens Plan.
 * Phase 14: the bar shows that same flexible money, so its parts add up to the number's own story, and
 * the usual pace is mentioned only when the month would end short (Insights always has it).
 */
export default function SafeToSpend({ data, onSetSalary }) {
  const { salaryHidden } = usePrivacy();
  if (!data) return null;

  if (data.salary == null || !data.commitmentsSet) {
    const [ask, button] = data.salary == null
      ? ["Set your salary to see what's safe to spend.", 'Set salary']
      : ["Set your monthly commitments to see what's safe to spend.", 'Set commitments'];
    return (
      <section aria-label="Safe to spend today" style={{ ...box, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <div style={{ fontSize: 14 }}>{ask}</div>
        {onSetSalary && <button type="button" onClick={onSetSalary} style={{ ...plainButton, ...small }}>{button}</button>}
      </section>
    );
  }

  const left = Number(data.flexibleLeft);
  const projected = data.projectedLeft == null ? null : Number(data.projectedLeft);
  const asOf = data.behind && inMonth(data.lastEntry, data.month) ? `, as of ${fmtDayMonth(data.lastEntry)}` : '';
  const days = `${data.daysLeft} ${data.daysLeft === 1 ? 'day' : 'days'}`;
  const above = (data.overCommitments ?? []).reduce((sum, o) => sum + Number(o.amount), 0);

  return (
    <section aria-label="Safe to spend today" style={box}>
      <div style={caption}>Safe to spend today</div>
      {salaryHidden ? (
        <>
          <div style={number}>{MASK}</div>
          <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>Hidden with your salary</div>
        </>
      ) : (
        <>
          {left < 0 ? (
            <>
              <div style={{ fontSize: 22, fontWeight: 700, marginTop: 4, color: RED }}>Nothing left to spend</div>
              <div style={{ fontSize: 14, marginTop: 2 }}>{fmtINR(-left)} over, with {days} to go{asOf}</div>
            </>
          ) : (
            <>
              <div style={number}>{fmtINR(Number(data.perDay))}</div>
              <div style={{ fontSize: 14, marginTop: 2 }}>{fmtINR(left)} left for {days}{asOf}</div>
            </>
          )}
          <Bar total={Number(data.flexible)} label={`Flexible money, ${fmtINR(Number(data.flexible))}`} parts={[
            { name: 'Everyday spent', amount: Number(data.everydaySpent), color: 'var(--spent)' },
            { name: 'Above a commitment', amount: above, color: 'var(--over)', optional: true },
            { name: 'Left', amount: left, color: 'var(--left)', optional: left < 0 },
          ]} />
          {projected != null && projected < 0 && (
            <div style={{ fontSize: 13, marginTop: 6, color: RED }}
                 title={`A usual everyday month: ${fmtINR(Number(data.typicalMonth))} (each category's typical month over your last 6 full months, commitments left out)`}>
              At your usual pace you'll end {monthName(data.month)} about <strong>{fmtINR(-projected)}</strong> short.
            </div>
          )}
        </>
      )}
    </section>
  );
}
