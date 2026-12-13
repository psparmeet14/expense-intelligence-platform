import { fmtDayShort } from '../lib/format.js';

const btn = {
  padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid oklch(0.82 0.07 80)', background: '#fff', color: 'oklch(0.4 0.07 70)', whiteSpace: 'nowrap',
};

/**
 * Says when the data is behind (Phase 13.1). The server decides (`behind`: the latest entry is
 * two or more days old) and then measures every current-month figure to that entry, so this
 * is where the user learns why — and can catch up. Takes the budget-vs-actual response the
 * Overview already has. `onAdd` is omitted for the read-only demo.
 */
export default function FreshnessBanner({ data, onAdd }) {
  if (!data?.partialMonth || !data.behind || !data.lastEntry) return null;
  const days = data.behindDays;
  return (
    <section role="status" aria-label="How current the data is"
             style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap',
                      marginBottom: 20, padding: '11px 16px', borderRadius: 12, fontSize: 13.5, lineHeight: 1.45,
                      background: 'oklch(0.975 0.03 85)', border: '1px solid oklch(0.88 0.06 85)', color: 'oklch(0.36 0.06 70)' }}>
      <div>
        <strong>Last entry {fmtDayShort(data.lastEntry)} — {days} {days === 1 ? 'day' : 'days'} ago.</strong>{' '}
        This month's figures are as of that day.
      </div>
      {onAdd && <button type="button" onClick={onAdd} style={btn}>Add an expense</button>}
    </section>
  );
}
