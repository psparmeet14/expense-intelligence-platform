import { useApi } from '../api/useApi.js';
import { aboveCommitments, fmtDayMonth, fmtINR, inMonth, monthLabel } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';
import Bar from './Bar.jsx';
import { GREEN, MUTED, RED, card, plainButton, small } from '../lib/ui.js';

const box = { ...card, marginBottom: 20 };
const smallBtn = { ...plainButton, ...small };

/**
 * The salary card (Phase 12; on Insights since 13.2): how the month's salary split into spent, invested and
 * left — and for the current month what's still spendable per day (flexible money left since
 * 13.3) and where the month is heading. What a past month kept is in its wrap-up, right above (13.4
 * part D). Every figure comes from /api/salary/month; this only formats. Hidden by the salary
 * privacy switch, bar included (its proportions would reveal the salary).
 */
export default function SalaryCard({ month, refreshKey = 0, onSetSalary }) {
  const { salaryHidden, toggleSalary } = usePrivacy();
  const { data } = useApi(month ? `/api/salary/month?month=${month}` : null, refreshKey);
  if (!data) return null;

  const title = `${monthLabel(data.month)} salary`;
  if (data.salary == null) {
    return (
      <section aria-label={title} style={{ ...box, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <div style={{ fontSize: 14 }}>Add your monthly salary to see how much is left each month.</div>
        {onSetSalary && <button type="button" onClick={onSetSalary} style={smallBtn}>Set salary</button>}
      </section>
    );
  }
  if (salaryHidden) {
    return (
      <section aria-label={title} style={{ ...box, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
        <div>
          <div style={{ fontSize: 13, fontWeight: 700 }}>{title}</div>
          <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>Salary details hidden</div>
        </div>
        <button type="button" onClick={toggleSalary} style={smallBtn}>Show</button>
      </section>
    );
  }

  const salary = Number(data.salary);
  const left = Number(data.left);
  const monthName = monthLabel(data.month).split(' ')[0];

  return (
    <section aria-label={title} style={box}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 12 }}>
        <div style={{ fontSize: 13, fontWeight: 700 }}>{title}</div>
        <div style={{ fontSize: 14, fontWeight: 600 }}>{fmtINR(salary)}</div>
      </div>

      <Bar total={salary} label={`Salary, ${fmtINR(salary)}`} parts={[
        { name: 'Spent', amount: Number(data.spent), color: 'var(--spent)' },
        { name: 'Invested', amount: Number(data.invested), color: 'var(--invested)' },
        left >= 0 ? { name: 'Left', amount: left, color: 'var(--left)' } : { name: 'Over by', amount: -left, color: RED, drawn: false },
      ]} />

      {data.current && <CurrentMonth data={data} monthName={monthName} />}
    </section>
  );
}

function CurrentMonth({ data, monthName }) {
  if (!data.commitmentsSet) {
    return (
      <div style={{ marginTop: 12, borderTop: '1px solid var(--line)', paddingTop: 10, fontSize: 14, color: MUTED }}>
        Set your monthly commitments on Plan to see what's safe to spend each day.
      </div>
    );
  }
  const left = Number(data.flexibleLeft);
  const projected = data.projectedLeft == null ? null : Number(data.projectedLeft);
  return (
    <div style={{ marginTop: 12, borderTop: '1px solid var(--line)', paddingTop: 10 }}>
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
      <div style={{ fontSize: 13, color: MUTED, marginTop: 3 }}>
        Flexible money {fmtINR(Number(data.flexible))}: salary − commitments {fmtINR(Number(data.commitments))}
        {' '}− set-asides {fmtINR(Number(data.setAsides))}. Everyday spending so far {fmtINR(Number(data.everydaySpent))}.
        {data.overCommitments?.length > 0 && <> {aboveCommitments(data.overCommitments)}</>}
      </div>
      <PaidFrom data={data} />
      {projected != null && (
        <div style={{ fontSize: 13, marginTop: 6, color: projected >= 0 ? 'var(--text)' : RED }}
             title={`A usual everyday month: ${fmtINR(Number(data.typicalMonth))} (each category's typical month over your last 6 full months, commitments left out)`}>
          At your usual pace you'll end {monthName} {projected >= 0
            ? <>with about <strong style={{ color: GREEN }}>{fmtINR(projected)}</strong> of flexible money left</>
            : <>about <strong>{fmtINR(-projected)}</strong> short</>}
        </div>
      )}
    </div>
  );
}

/** "Spent ₹X, ₹Y of it paid from your Phone set-aside." — set-aside money, so not everyday spending. */
function PaidFrom({ data }) {
  const items = data.paidFromItems || [];
  if (!items.length) return null;
  const total = Number(data.paidFromSetAsides);
  return (
    <div style={{ fontSize: 13, color: MUTED, marginTop: 4 }}>
      Spent {fmtINR(Number(data.spent))}, {fmtINR(total)} of it paid from{' '}
      {items.length === 1
        ? <>your {items[0].name} set-aside.</>
        : <>set-asides ({items.map((i) => `${i.name} ${fmtINR(Number(i.amount))}`).join(' · ')}).</>}
    </div>
  );
}
