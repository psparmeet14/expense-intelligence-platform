import { useState } from 'react';
import { aboveCommitments, fmtDayShort, fmtINR, fmtOver, listOf, weekRange } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import { LINE, MUTED, RED, caption, mainButton, plainButton, small } from '../lib/ui.js';

export const cardButton = { ...plainButton, ...small };

/** A line with its buttons at the end, or under it where there's no room. */
export const cardRow = { display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '6px 12px', flexWrap: 'wrap' };

/**
 * The card both the check-in and the wrap-up are drawn in. On Home (`ready` is what its row says, and `when`)
 * it's one row that Check opens in place, and only `now`, what can't wait for that, shows with it (Phase 14).
 * Without `ready`, in Insights, it's open. `onDone` (a promise) is left out for the demo.
 */
export function CardFrame({ title, ready, when, now, onDone, children }) {
  const [open, setOpen] = useState(!ready);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  async function done() {
    setBusy(true);
    setError(null);
    try {
      await onDone();
    } catch (err) {
      setError(err.message);
      setBusy(false);
    }
  }

  return (
    <section aria-label={title}
             style={{ background: 'var(--quiet)', border: LINE, borderRadius: 12,
                      padding: ready ? '9px 9px 9px 16px' : '12px 16px', fontSize: 14, lineHeight: 1.45 }}>
      {ready ? (
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
          <h2 style={{ margin: 0, fontSize: 14, fontWeight: 600 }}>
            {ready}{when && <span style={{ fontWeight: 400, color: MUTED }}> · <span style={{ whiteSpace: 'nowrap' }}>{when}</span></span>}
          </h2>
          <button type="button" onClick={() => setOpen(!open)} aria-expanded={open} style={{ ...cardButton, flex: 'none' }}>{open ? 'Close' : 'Check'}</button>
        </div>
      ) : <h2 style={{ ...caption, margin: '0 0 6px' }}>{title}</h2>}
      {(now || open) && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 5, ...(ready ? { padding: '6px 7px 3px 0' } : null) }}>
          {now}
          {open && children}
        </div>
      )}
      {open && onDone && (
        <div style={{ display: 'flex', justifyContent: 'flex-end', alignItems: 'center', gap: 10, marginTop: 5 }}>
          {error && <span role="alert" style={{ fontSize: 13, color: RED }}>{error}</span>}
          <button type="button" onClick={done} disabled={busy}
                  style={{ ...mainButton, ...small }}>
            {busy ? 'Saving…' : 'Done'}
          </button>
        </div>
      )}
    </section>
  );
}

/**
 * "Is everything in?" with what to do about it. While it asks about the last entry it stands in for the
 * banner on Home, so the question is on screen once. The demo gets the question without the buttons.
 */
export function AskIn({ children, onAdd, onNothingSince }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  async function nothingSince() {
    setBusy(true);
    setError(null);
    try {
      await onNothingSince();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div style={cardRow}>
      <span>
        {children}
        {error && <span role="alert" style={{ display: 'block', color: RED }}>{error}</span>}
      </span>
      {(onAdd || onNothingSince) && (
        <span style={{ display: 'flex', gap: 8 }}>
          {onAdd && <button type="button" onClick={onAdd} style={cardButton}>Add</button>}
          {onNothingSince && (
            <button type="button" onClick={nothingSince} disabled={busy} style={cardButton} title="Everything up to today is logged">Nothing since</button>
          )}
        </span>
      )}
    </div>
  );
}

/** The database is the only copy of what's logged in the app, so a backup that stopped is worth a line. */
export function BackupLine({ daysAgo }) {
  if (daysAgo == null) return null;
  return <div style={{ color: RED }}>The last backup was {daysAgo} days ago. It normally runs every hour while your Mac is awake.</div>;
}

const limitOf = (b) => `its ${fmtINR(Number(b.budget))} ${b.commitment ? 'commitment' : 'budget'}`;

/**
 * The weekly check-in (Phase 13.4 part D): the last full week, from Monday until Done. Every figure and
 * which lines there are come from /api/check-in; this only words them. With the salary hidden, what the
 * plan allows is masked. What's missing, and a backup that stopped, show without opening it.
 */
export default function CheckIn({ week, backupDaysAgo, onAdd, onNothingSince, onDone }) {
  const { salaryHidden } = usePrivacy();
  const allowed = week.allowed == null ? null : Number(week.allowed);
  const budgets = week.headingOver;
  const over = budgets.filter((b) => b.over != null);
  const heading = budgets.filter((b) => b.over == null);
  const overs = week.overCommitments || [];

  return (
    <CardFrame title={`Your week · ${weekRange(week.start, week.end)}`} ready="Your week is ready" when={weekRange(week.start, week.end)}
               now={(!week.everythingIn || backupDaysAgo != null) && (
                 <>
                   {!week.everythingIn && (
                     <AskIn onAdd={onAdd} onNothingSince={onNothingSince}>Last entry {fmtDayShort(week.lastEntry)}. <strong>Is everything in?</strong></AskIn>
                   )}
                   <BackupLine daysAgo={backupDaysAgo} />
                 </>
               )} onDone={onDone}>
      {week.everythingIn && <div>Everything's in up to {fmtDayShort(week.end)}.</div>}

      <div>
        You spent <strong>{fmtINR(Number(week.spent))}</strong> on everyday things{week.everythingIn ? '' : ' so far'}.
        {allowed != null && (salaryHidden || allowed > 0
          ? <> Your plan allows about {salaryHidden ? MASK : fmtINR(allowed)} a week.</>
          : <> Your plan leaves nothing for everyday spending.</>)}
      </div>

      {overs.length > 0 && <div>{aboveCommitments(overs)}</div>}
      {week.above && <div>{week.above.category} was <strong>{fmtINR(Number(week.above.amount))}</strong> above your usual week.</div>}
      {over.length === 1 && <div>{over[0].category} is over {limitOf(over[0])} by {fmtOver(over[0].over)}.</div>}
      {over.length > 1 && <div>{listOf(over.map((b) => b.category))} are over their budgets.</div>}
      {heading.length === 1 && <div>{heading[0].category} is heading over {limitOf(heading[0])}.</div>}
      {heading.length > 1 && <div>{listOf(heading.map((b) => b.category))} are heading over their budgets.</div>}
      {week.compared && !week.above && budgets.length === 0 && overs.length === 0 && <div style={{ color: MUTED }}>Nothing stood out.</div>}
    </CardFrame>
  );
}
