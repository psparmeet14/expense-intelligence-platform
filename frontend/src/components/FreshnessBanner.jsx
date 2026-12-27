import { useState } from 'react';
import { fmtDayShort, inMonth } from '../lib/format.js';

const btn = {
  padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid oklch(0.82 0.07 80)', background: '#fff', color: 'oklch(0.4 0.07 70)', whiteSpace: 'nowrap',
};

/**
 * Says when the data is behind (Phase 13.1). The server decides (`behind`: the day it's logged up
 * to is two or more days ago — the latest everyday expense, as fixed costs can be entered ahead, or
 * the day the owner said nothing was missing) and then measures every current-month figure to that
 * day, so this is where the user learns why — and can catch up: add what's missing, or **Nothing
 * since** (Phase 13.4), because a day without spending looks the same as a day not logged. Takes the budget-vs-actual response the Overview already has, shown only
 * once it is for the selected `month` (not the previous month's while switching). `onAdd` and
 * `onNothingSince` (a promise) are omitted for the read-only demo. `compact` (Home, Phase 13.2) keeps it to a slim strip.
 */
export default function FreshnessBanner({ month, data, onAdd, onNothingSince, compact = false }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  if (!data?.partialMonth || data.month !== month || !data.behind || !data.lastEntry) return null;
  const days = data.behindDays;
  const small = compact ? { ...btn, padding: '5px 10px' } : btn;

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
    <section role="status" aria-label="How current the data is"
             style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: compact ? 10 : 12,
                      flexWrap: 'wrap', marginBottom: compact ? 12 : 20,
                      padding: compact ? '8px 12px' : '11px 16px', borderRadius: compact ? 10 : 12,
                      fontSize: compact ? 12.5 : 13.5, lineHeight: compact ? 1.4 : 1.45,
                      background: 'oklch(0.975 0.03 85)', border: '1px solid oklch(0.88 0.06 85)', color: 'oklch(0.36 0.06 70)' }}>
      <div>
        <strong>Logged up to {fmtDayShort(data.lastEntry)} — {days} {days === 1 ? 'day' : 'days'} ago.</strong>{' '}
        {inMonth(data.lastEntry, month) ? "This month's figures are as of that day." : 'Nothing logged this month yet.'}
        {error && <div role="alert" style={{ color: 'oklch(0.5 0.15 25)' }}>{error}</div>}
      </div>
      {(onAdd || onNothingSince) && (
        <div style={{ display: 'flex', gap: 8 }}>
          {onAdd && <button type="button" onClick={onAdd} style={small}>{compact ? 'Add' : 'Add an expense'}</button>}
          {onNothingSince && (
            <button type="button" onClick={nothingSince} disabled={busy} style={small}
                    title="Everything up to today is logged">Nothing since</button>
          )}
        </div>
      )}
    </section>
  );
}
