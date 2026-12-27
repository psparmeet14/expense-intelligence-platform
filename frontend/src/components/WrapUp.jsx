import { useState } from 'react';
import { fmtDayShort, fmtINR, listOf, monthName, nextMonth } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';
import { AskIn, BackupLine, cardButton, CardFrame, cardRow } from './CheckIn.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.16 25)';
const subhead = { fontSize: 13, fontWeight: 600, marginTop: 4 };
const row = { display: 'flex', justifyContent: 'space-between', flexWrap: 'wrap', gap: '0 16px', maxWidth: 460, fontSize: 13.5 };

/** "28.5% of your salary", with what it's made of. Part of what was invested can come from earlier savings. */
function Kept({ kept }) {
  if (kept.overspent != null) {
    return <div>You spent <strong style={{ color: RED }}>{fmtINR(Number(kept.overspent))}</strong> more than your salary.</div>;
  }
  const unspent = Number(kept.unspentPct);
  return (
    <div>
      You kept <strong>{Number(kept.pct)}%</strong> of your salary: {Number(kept.investedPct)}% invested{' '}
      {unspent >= 0 ? `+ ${unspent}% unspent.` : `− ${-unspent}% taken from earlier savings.`}
      {kept.targetPct != null && ` Your target is ${Number(kept.targetPct)}%.`}
    </div>
  );
}

function AgainstThePlan({ left }) {
  return left >= 0
    ? <div><strong>{fmtINR(left)}</strong> of flexible money was left over.</div>
    : <div>You went <strong style={{ color: RED }}>{fmtINR(-left)}</strong> over your flexible money.</div>;
}

const amountOr = (n, word) => (Number(n) > 0 ? `${fmtINR(Number(n))} ${word}` : `nothing ${word}`);

/**
 * A finished month, wrapped up (Phase 13.4 part D), from /api/check-in on Home and /api/wrap-up in
 * Insights, where it has no buttons and nothing about the month ahead (`past`). What's kept and how the
 * plan went hide with the salary, whether it was over included; spending and set-asides don't. `folded`
 * (a phone's Home) keeps the two lists behind Show more, so that safe to spend stays on the first screen.
 */
export default function WrapUp({ data, past = false, folded = false, backupDaysAgo, onAdd, onNothingSince, onDone, onOpenPlan }) {
  const { salaryHidden } = usePrivacy();
  const [open, setOpen] = useState(!folded);
  const name = monthName(data.month);
  const missing = data.notRecorded;
  const asks = !data.everythingIn || missing.length > 0;
  const gaps = [
    !data.everythingIn && data.lastEntry && `Last entry ${fmtDayShort(data.lastEntry)}.`,
    missing.length > 0 && `Nothing recorded for ${listOf(missing)}${past ? '' : ' yet'}.`,
  ].filter(Boolean).join(' ');
  const left = data.flexibleLeft == null ? null : Number(data.flexibleLeft);

  return (
    <CardFrame title={`${name}, wrapped up`} onDone={onDone}>
      {past
        ? gaps && <div style={{ color: MUTED }}>{gaps}</div>
        : asks
          ? <AskIn onAdd={onAdd} onNothingSince={data.everythingIn ? undefined : onNothingSince}><strong>Is everything in for {name}?</strong> {gaps}</AskIn>
          : <div>Everything's in for {name}.</div>}

      {salaryHidden
        ? (data.kept || left != null) && <div style={{ color: MUTED }}>What you kept, and how your plan went, are hidden with your salary.</div>
        : <>{data.kept && <Kept kept={data.kept} />}{left != null && <AgainstThePlan left={left} />}</>}

      {open && data.different.length > 0 && (
        <div>
          <div style={subhead}>What was different from a typical month</div>
          {data.different.map((d) => {
            const amount = Number(d.amount);
            return <div key={d.category} style={row}><span>{d.category}</span><span>{fmtINR(Math.abs(amount))} {amount > 0 ? 'more' : 'less'}</span></div>;
          })}
        </div>
      )}
      {open && data.compared && data.different.length === 0 && <div style={{ color: MUTED }}>Every category was close to its typical month.</div>}

      {open && data.setAsides.length > 0 && (
        <div>
          <div style={subhead}>Set-asides</div>
          {data.setAsides.map((s) => (
            <div key={s.id} style={row}>
              <span>{s.name}</span>
              <span style={{ color: MUTED }}>{amountOr(s.added, 'added')} · {amountOr(s.paid, 'paid')} · {fmtINR(Number(s.balance))} saved</span>
            </div>
          ))}
        </div>
      )}

      {folded && (data.different.length > 0 || data.setAsides.length > 0) && (
        <button type="button" onClick={() => setOpen(!open)} aria-expanded={open}
                style={{ alignSelf: 'flex-start', padding: 0, border: 'none', background: 'none', cursor: 'pointer', font: 'inherit', fontSize: 13.5, fontWeight: 600, color: 'oklch(0.45 0.1 255)' }}>
          {open ? 'Show less' : 'Show more'}
        </button>
      )}

      {!past && data.overBudget.length > 0 && (
        <div style={cardRow}>
          <span>
            For {monthName(nextMonth(data.month))}: {listOf(data.overBudget)} went over {data.overBudget.length === 1 ? 'its budget' : 'their budgets'} three
            months in a row.
          </span>
          {onOpenPlan && <button type="button" onClick={onOpenPlan} style={cardButton}>Open Plan</button>}
        </div>
      )}
      <BackupLine daysAgo={backupDaysAgo} />
    </CardFrame>
  );
}
