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
                  style={{ padding: '8px 12px', borderRadius: 999, fontSize: 14, fontWeight: 600, cursor: 'pointer',
                           maxWidth: '100%', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap',
                           border: `1px solid var(${on ? '--picked-text' : '--edge'})`,
                           background: on ? 'var(--picked-bg)' : 'var(--card)', color: on ? 'var(--picked-text)' : 'var(--text)' }}>
            {capitalize(u.label)} {fmtMoney(u.amount)}
          </button>
        );
      })}
    </div>
  );
}
