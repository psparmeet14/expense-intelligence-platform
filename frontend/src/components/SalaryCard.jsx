import { useApi } from '../api/useApi.js';
import { fmtDayMonth, fmtINR, inMonth, monthLabel } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px', marginBottom: 20 };
const RED = 'oklch(0.5 0.16 25)';
const GREEN = 'oklch(0.48 0.12 150)';
const SEG = { spent: 'oklch(0.42 0.02 260)', invested: 'oklch(0.6 0.11 255)', left: 'oklch(0.72 0.13 150)' };

const smallBtn = {
  padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)',
};

/**
 * The salary card (Phase 12; on Insights since 13.2): how the month's salary split into spent, invested and
 * left — and for the current month what's still spendable per day (flexible money left since
 * 13.3) and where the month is heading. Every figure comes from /api/salary/month; this only
 * formats. Hidden by the salary privacy switch, bar included (its proportions would reveal the
 * salary).
 */
export default function SalaryCard({ month, refreshKey = 0, onSetSalary }) {
  const { salaryHidden, toggleSalary } = usePrivacy();
  const { data } = useApi(month ? `/api/salary/month?month=${month}` : null, refreshKey);
  if (!data) return null;

  const title = `${monthLabel(data.month)} salary`;
  if (data.salary == null) {
    return (
      <section aria-label={title} style={{ ...card, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <div style={{ fontSize: 14 }}>Add your monthly salary to see how much is left each month.</div>
        {onSetSalary && <button type="button" onClick={onSetSalary} style={smallBtn}>Set salary</button>}
      </section>
    );
  }
  if (salaryHidden) {
    return (
      <section aria-label={title} style={{ ...card, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
        <div>
          <div style={{ fontSize: 13, fontWeight: 700 }}>{title}</div>
          <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>Salary details hidden</div>
        </div>
        <button type="button" onClick={toggleSalary} style={smallBtn}>Show</button>
      </section>
    );
  }

  const salary = Number(data.salary);
  const spent = Number(data.spent);
  const invested = Number(data.invested);
  const left = Number(data.left);
  const monthName = monthLabel(data.month).split(' ')[0];

  return (
    <section aria-label={title} style={card}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 12 }}>
        <div style={{ fontSize: 13, fontWeight: 700 }}>{title}</div>
        <div style={{ fontSize: 14, fontWeight: 600 }}>{fmtINR(salary)}</div>
      </div>

      <SalaryBar data={data} />
      <div style={{ display: 'flex', gap: 14, flexWrap: 'wrap', fontSize: 12.5, color: MUTED }}>
        <Legend color={SEG.spent} text={`Spent ${fmtINR(spent)}`} />
        <Legend color={SEG.invested} text={`Invested ${fmtINR(invested)}`} />
        <Legend color={left >= 0 ? SEG.left : RED} text={left >= 0 ? `Left ${fmtINR(left)}` : `Over by ${fmtINR(-left)}`} />
      </div>

      {data.current ? <CurrentMonth data={data} monthName={monthName} /> : <PastMonth data={data} />}
    </section>
  );
}

/**
 * How the month's salary split: spent · invested · left. Over budget, the outflows scale to fill
 * the bar instead of overflowing it. Its proportions reveal the salary, so callers hide it with it.
 */
export function SalaryBar({ data, height = 12, margin = '10px 0 8px' }) {
  const salary = Number(data.salary);
  const spent = Number(data.spent);
  const invested = Number(data.invested);
  const left = Number(data.left);
  const scale = Math.max(salary, spent + invested);
  const width = (v) => `${Math.max(0, (v / scale) * 100)}%`;
  return (
    <div role="img" aria-label={`spent ${fmtINR(spent)}, invested ${fmtINR(invested)}, left ${fmtINR(left)}`}
         style={{ display: 'flex', height, borderRadius: 99, overflow: 'hidden', background: 'oklch(0.95 0.004 260)', margin }}>
      <div style={{ width: width(spent), background: SEG.spent }} />
      <div style={{ width: width(invested), background: SEG.invested }} />
      {left > 0 && <div style={{ width: width(left), background: SEG.left }} />}
    </div>
  );
}

function CurrentMonth({ data, monthName }) {
  if (!data.commitmentsSet) {
    return (
      <div style={{ marginTop: 12, borderTop: '1px solid oklch(0.95 0.004 260)', paddingTop: 10, fontSize: 13.5, color: MUTED }}>
        Set your monthly commitments on Plan to see what's safe to spend each day.
      </div>
    );
  }
  const left = Number(data.flexibleLeft);
  const projected = data.projectedLeft == null ? null : Number(data.projectedLeft);
  return (
    <div style={{ marginTop: 12, borderTop: '1px solid oklch(0.95 0.004 260)', paddingTop: 10 }}>
      <div style={{ fontSize: 16, fontWeight: 700, color: left < 0 ? RED : 'inherit' }}>
        {/* Behind (Phase 13.1): the server counted the days from the last entry — say so. A last
            entry in an earlier month means the whole month is still ahead: no "as of". */}
        {data.behind && inMonth(data.lastEntry, data.month) && <>As of {fmtDayMonth(data.lastEntry)}: </>}
        {left >= 0
          ? data.behind
            ? <>{fmtINR(left)} to spend over {data.daysLeft} days → about {fmtINR(Number(data.perDay))} a day</>
            : <>{fmtINR(left)} to spend · {data.daysLeft} {data.daysLeft === 1 ? 'day' : 'days'} to go → about {fmtINR(Number(data.perDay))} a day</>
          : <>Nothing left to spend — {fmtINR(-left)} over</>}
      </div>
      <div style={{ fontSize: 12.5, color: MUTED, marginTop: 3 }}>
        Flexible money {fmtINR(Number(data.flexible))}: salary − commitments {fmtINR(Number(data.commitments))}
        {' '}− set-asides {fmtINR(Number(data.setAsides))}. Everyday spending so far {fmtINR(Number(data.everydaySpent))}.
      </div>
      <PaidFrom data={data} />
      {projected != null && (
        <div style={{ fontSize: 13, marginTop: 6, color: projected >= 0 ? 'oklch(0.34 0.01 260)' : RED }}
             title={`A usual everyday month: ${fmtINR(Number(data.typicalMonth))} (each category's typical month over your last 6 full months, commitments left out)`}>
          At your usual pace you'll end {monthName} {projected >= 0
            ? <>with about <strong style={{ color: GREEN }}>{fmtINR(projected)}</strong> of flexible money left</>
            : <>about <strong>{fmtINR(-projected)}</strong> short</>}
        </div>
      )}
    </div>
  );
}

/**
 * Past month (Phase 13.1): what was KEPT — salary minus spending, investments included — the
 * one savings measure, checked against the savings target. Phase 13.3: a month with a purchase
 * paid from a set-aside spends more, and the card says how much of it came from there.
 */
function PastMonth({ data }) {
  const kept = Number(data.kept);
  const pct = Number(data.keptPct);
  const invested = Number(data.invested);
  const left = Number(data.left);
  const target = data.savingsTargetPct == null ? null : Number(data.savingsTargetPct);
  return (
    <>
      {kept < 0
        ? <div style={{ marginTop: 12, fontSize: 14, fontWeight: 600, color: RED }}>Spent {fmtINR(-kept)} more than your salary</div>
        : (
          <div style={{ marginTop: 12, fontSize: 14 }}>
            <strong>Kept {fmtINR(kept)}</strong> <span style={{ color: MUTED }}>({pct}% of salary)</span>
            <span style={{ color: MUTED }}>
              {left >= 0
                ? `: ${fmtINR(invested)} invested + ${fmtINR(left)} unspent`
                : `: invested ${fmtINR(invested)}, ${fmtINR(-left)} of it from earlier savings`}
            </span>
            {target != null && (
              <span style={{ marginLeft: 8, fontSize: 12.5, fontWeight: 600, color: pct >= target ? GREEN : 'oklch(0.5 0.12 75)' }}>
                {pct >= target ? `✓ met your ${target}% target` : `below your ${target}% target`}
              </span>
            )}
          </div>
        )}
      <PaidFrom data={data} />
    </>
  );
}

/** "Spent ₹X, ₹Y of it paid from your Phone set-aside." — set-aside money, so not everyday spending. */
function PaidFrom({ data }) {
  const items = data.paidFromItems || [];
  if (!items.length) return null;
  const total = Number(data.paidFromSetAsides);
  return (
    <div style={{ fontSize: 12.5, color: MUTED, marginTop: 4 }}>
      Spent {fmtINR(Number(data.spent))}, {fmtINR(total)} of it paid from{' '}
      {items.length === 1
        ? <>your {items[0].name} set-aside.</>
        : <>set-asides ({items.map((i) => `${i.name} ${fmtINR(Number(i.amount))}`).join(' · ')}).</>}
    </div>
  );
}

function Legend({ color, text }) {
  return (
    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
      <span style={{ width: 9, height: 9, borderRadius: 3, background: color }} />{text}
    </span>
  );
}
