import { fmtINR } from '../lib/format.js';

/** The set-asides an entry can be paid from, plus the one it already uses if that's closed and spent by now. */
export function paySources(setAsides, entry) {
  if (entry?.setAsideId == null || setAsides.some((a) => a.id === entry.setAsideId)) return setAsides;
  return [...setAsides, { id: entry.setAsideId, name: entry.setAsideName ?? 'Closed', closed: true }];
}

/** "Pay from" (Phase 13.3): a set-aside's id as a string, or '' for this month's money. */
export default function PayFromSelect({ id = 'payFrom', sources, value, onChange, style, disabled = false }) {
  return (
    <select id={id} value={value} disabled={disabled} onChange={(e) => onChange(e.target.value)} style={style}>
      <option value="">This month's money</option>
      {sources.map((a) => (
        <option key={a.id} value={String(a.id)}>{a.name} set-aside ({a.closed ? 'closed' : `${fmtINR(Number(a.balance))} in it`})</option>
      ))}
    </select>
  );
}
