import { monthLabel, isCurrentMonth } from '../lib/format.js';

const btn = {
  width: 34,
  height: 36,
  border: '1px solid oklch(0.9 0.004 260)',
  background: '#fff',
  fontSize: 15,
  color: 'oklch(0.4 0.01 260)',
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
      <span style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' }}>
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
            border: '1px solid oklch(0.9 0.004 260)',
            borderLeft: 'none',
            borderRight: 'none',
            background: '#fff',
            height: 36,
            padding: '0 34px 0 14px',
            fontFamily: 'inherit',
            fontSize: 14,
            fontWeight: 600,
            color: 'oklch(0.24 0.01 260)',
            cursor: 'pointer',
            minWidth: 150,
          }}
        >
          {months.map((m) => (
            <option key={m} value={m}>
              {monthLabel(m)}{isCurrentMonth(m) ? ' · partial' : ''}
            </option>
          ))}
        </select>
        <span style={{ position: 'absolute', right: 12, top: '50%', transform: 'translateY(-50%)', pointerEvents: 'none', fontSize: 10, color: 'oklch(0.55 0.01 260)' }}>▼</span>
      </div>
      <button onClick={() => step(1)} disabled={idx >= months.length - 1} style={{ ...btn, borderRadius: '0 8px 8px 0' }}>›</button>
      {isCurrentMonth(value) && (
        <span style={{ marginLeft: 4, fontSize: 11, fontWeight: 600, letterSpacing: '.04em', color: 'oklch(0.5 0.03 255)', background: 'oklch(0.95 0.02 255)', border: '1px solid oklch(0.88 0.03 255)', padding: '4px 9px', borderRadius: 999 }}>
          PARTIAL MONTH
        </span>
      )}
    </div>
  );
}
