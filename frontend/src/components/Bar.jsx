import { fmtINR } from '../lib/format.js';
import { MUTED } from '../lib/ui.js';

/**
 * One amount and what it's made of (Phase 14), with every part named and written out below, so the colours
 * never stand alone. `parts` come in order: { name, amount, color }. An `optional` part is left out at zero
 * or less, and one that isn't `drawn` is only written out. When the parts come to more than `total`, they fill the bar instead of overflowing it. Its
 * proportions can reveal the salary, so callers hide it with it.
 */
export default function Bar({ total, parts, label, height = 10 }) {
  const shown = parts.filter((p) => p.amount > 0 || !p.optional);
  const drawn = shown.filter((p) => p.amount > 0 && p.drawn !== false);
  const scale = Math.max(total, drawn.reduce((sum, p) => sum + p.amount, 0)) || 1;
  return (
    <>
      <div role="img" aria-label={`${label}: ${shown.map((p) => `${p.name.toLowerCase()} ${fmtINR(p.amount)}`).join(', ')}`}
           style={{ display: 'flex', gap: 2, height, borderRadius: 99, overflow: 'hidden', background: 'var(--track)', margin: '10px 0 7px' }}>
        {drawn.map((p) => <div key={p.name} style={{ width: `${(p.amount / scale) * 100}%`, background: p.color }} />)}
      </div>
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '2px 14px', fontSize: 13, color: MUTED }}>
        {shown.map((p) => (
          <span key={p.name} style={{ display: 'inline-flex', alignItems: 'center', gap: 6, whiteSpace: 'nowrap' }}>
            <span style={{ width: 9, height: 9, borderRadius: 3, background: p.color }} />{p.name} {fmtINR(p.amount)}
          </span>
        ))}
      </div>
    </>
  );
}
