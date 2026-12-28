import { PieChart, Pie, Cell } from 'recharts';
import { fmtINR, monthLabel } from '../lib/format.js';
import { categoryColor } from '../lib/palette.js';
import { MUTED, card, shimmer } from '../lib/ui.js';


const shimmerCircle = { ...shimmer, width: 172, height: 172, borderRadius: '50%' };

/** '18.9' → '19%' when >=10, '1.5%' below — the design's pct display rule. */
const pctText = (pct) => `${pct >= 10 ? Math.round(pct) : pct.toFixed(1)}%`;

export default function CategoryBreakdown({ month, data, loading, error, onSelectCategory }) {
  const label = monthLabel(month);
  const items = data?.items ?? [];
  const pick = onSelectCategory ?? (() => {});

  return (
    <div style={{ ...card, padding: '22px 24px 24px' }}>
      <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em' }}>Where it went — {label}</h2>
      <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>Spending by category (investments not included)</div>

      {loading && (
        <div style={{ display: 'flex', justifyContent: 'center', padding: '24px 0' }}>
          <div style={shimmerCircle} />
        </div>
      )}

      {!loading && error && (
        <div style={{ padding: '52px 0', textAlign: 'center', color: 'var(--over)', fontSize: 14, fontWeight: 600 }}>
          Could not load data — {String(error.message || error)}
        </div>
      )}

      {!loading && !error && data && items.length === 0 && (
        <div style={{ padding: '52px 0', textAlign: 'center', color: 'var(--muted)' }}>
          <div style={{ width: 34, height: 34, borderRadius: '50%', border: '2px dashed var(--edge)', margin: '0 auto 12px' }} />
          <div style={{ fontSize: 14, fontWeight: 600, color: 'var(--text)' }}>No spending recorded</div>
        </div>
      )}

      {!loading && !error && data && items.length > 0 && (
        <div style={{ display: 'flex', alignItems: 'center', gap: 20, marginTop: 16, flexWrap: 'wrap' }}>
          <div style={{ position: 'relative', width: 172, height: 172, flex: 'none' }}>
            <PieChart width={172} height={172}>
              <Pie
                data={items}
                dataKey="total"
                nameKey="category"
                cx="50%"
                cy="50%"
                innerRadius={52}
                outerRadius={76}
                startAngle={90}
                endAngle={-270}
                stroke="none"
                isAnimationActive={false}
              >
                {items.map((it) => (
                  <Cell key={it.category} fill={categoryColor(it.category)}
                        style={{ cursor: 'pointer', outline: 'none' }}
                        onClick={() => pick(it.category)} />
                ))}
              </Pie>
            </PieChart>
            <div style={{ position: 'absolute', inset: 0, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', textAlign: 'center', pointerEvents: 'none' }}>
              <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.08em', textTransform: 'uppercase', color: 'var(--muted)' }}>Total spent</div>
              <div style={{ fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em', marginTop: 2 }}>{fmtINR(data.totalSpent)}</div>
            </div>
          </div>
          <div style={{ flex: 1, minWidth: 180, display: 'flex', flexDirection: 'column', gap: 9 }}>
            {items.map((it) => (
              <button
                key={it.category}
                type="button"
                onClick={() => pick(it.category)}
                title={`View ${it.category} transactions`}
                style={{ display: 'flex', alignItems: 'center', gap: 10, width: '100%', border: 'none', background: 'none', padding: '3px 4px', margin: '0 -4px', borderRadius: 6, cursor: 'pointer', textAlign: 'left', font: 'inherit', color: 'inherit' }}
                onMouseEnter={(e) => { e.currentTarget.style.background = 'var(--hover)'; }}
                onMouseLeave={(e) => { e.currentTarget.style.background = 'none'; }}
              >
                <div style={{ width: 10, height: 10, borderRadius: 3, background: categoryColor(it.category), flex: 'none' }} />
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ fontSize: 14, fontWeight: 600 }}>{it.category}</div>
                </div>
                <div style={{ textAlign: 'right' }}>
                  <div style={{ fontSize: 14, fontWeight: 600 }}>{fmtINR(it.total)}</div>
                  <div style={{ fontSize: 12, color: 'var(--muted)' }}>{pctText(it.pctOfTotal)}</div>
                </div>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
