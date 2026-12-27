import { capitalize, fmtMoney } from '../lib/format.js';
import { USUALS, useKept } from '../lib/kept.js';

/**
 * What you log most (Phase 13.4), as buttons: a tap fills the whole form. The server picks them
 * and their amounts. Shows nothing until there are some.
 */
export default function Usuals({ chosen, onPick }) {
  const usuals = useKept(USUALS);
  if (!Array.isArray(usuals) || usuals.length === 0) return null;
  return (
    <div role="group" aria-label="Your usuals" style={{ display: 'flex', flexWrap: 'wrap', gap: 7, marginBottom: 14 }}>
      {usuals.map((u) => {
        const on = chosen?.label === u.label;
        return (
          <button key={u.label} type="button" aria-pressed={on} onClick={() => onPick(u)}
                  style={{ padding: '8px 12px', borderRadius: 999, fontSize: 13.5, fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit',
                           maxWidth: '100%', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap',
                           border: `1px solid ${on ? 'oklch(0.55 0.12 150)' : 'oklch(0.86 0.02 150)'}`,
                           background: on ? 'oklch(0.94 0.05 150)' : 'oklch(0.98 0.012 150)', color: 'oklch(0.34 0.06 150)' }}>
            {capitalize(u.label)} {fmtMoney(u.amount)}
          </button>
        );
      })}
    </div>
  );
}
