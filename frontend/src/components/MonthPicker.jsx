import { monthLabel, isCurrentMonth } from '../lib/format.js';
import { tag } from '../lib/ui.js';

const btn = {
  width: 34,
  height: 36,
  border: '1px solid var(--edge)',
  background: 'var(--card)',
  fontSize: 16,
  color: 'var(--text)',
  cursor: 'pointer',
  display: 'flex',
  alignItems: 'center',
  justifyContent: 'center',
};

export default function MonthPicker({ months, value, onChange }) {
  const idx = months.indexOf(value);
  const step = (d) => {
    const n = Math.min(months.length - 1, Math.max(0, idx + d));
    onChange(months[n]);
  };

  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
      <span style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'var(--muted)' }}>
        Month
      </span>
      <button onClick={() => step(-1)} disabled={idx <= 0} style={{ ...btn, borderRadius: '8px 0 0 8px' }}>‹</button>
      <div style={{ position: 'relative', margin: '0 -10px' }}>
        <select
          value={value}
          onChange={(e) => onChange(e.target.value)}
          style={{
            appearance: 'none',
            WebkitAppearance: 'none',
            border: '1px solid var(--edge)',
            borderLeft: 'none',
            borderRight: 'none',
            background: 'var(--card)',
            height: 36,
            padding: '0 34px 0 14px',
            fontSize: 14,
            fontWeight: 600,
            color: 'var(--text)',
            cursor: 'pointer',
            minWidth: 150,
          }}
        >
          {months.map((m) => (
            <option key={m} value={m}>
              {monthLabel(m)}{isCurrentMonth(m) ? ' · so far' : ''}
            </option>
          ))}
        </select>
        <span style={{ position: 'absolute', right: 12, top: '50%', transform: 'translateY(-50%)', pointerEvents: 'none', fontSize: 12, color: 'var(--muted)' }}>▼</span>
      </div>
      <button onClick={() => step(1)} disabled={idx >= months.length - 1} style={{ ...btn, borderRadius: '0 8px 8px 0' }}>›</button>
      {isCurrentMonth(value) && (
        <span style={{ ...tag('picked'), marginLeft: 4, letterSpacing: '.04em', padding: '4px 9px' }}>
          IN PROGRESS
        </span>
      )}
    </div>
  );
}
