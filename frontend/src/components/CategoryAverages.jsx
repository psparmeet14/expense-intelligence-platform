import { fmtINR, monthLabel } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const th = { textAlign: 'right', fontSize: 11, fontWeight: 600, letterSpacing: '.04em', textTransform: 'uppercase', color: MUTED, padding: '6px 10px', whiteSpace: 'nowrap' };
const td = { textAlign: 'right', fontSize: 13.5, padding: '7px 10px', fontFeatureSettings: "'tnum' 1" };

const DRIFT = 0.10;   // ±10% avg12 vs all-time → the category is trending
const SPIKY = 0.25;   // |mean−median|/median → one-off spikes distort the mean
const SPARSE = 3;     // ≤ this many active months in 12 → don't over-trust the average

/** avg12 vs all-time: ↑ growing, ↓ shrinking, → steady (within ±10%). */
function drift(avg12, avgAll) {
  if (!avgAll) return { arrow: '→', color: MUTED };
  const d = (avg12 - avgAll) / avgAll;
  if (d > DRIFT) return { arrow: '↑', color: 'oklch(0.55 0.14 25)' };   // spending more
  if (d < -DRIFT) return { arrow: '↓', color: 'oklch(0.55 0.12 150)' }; // spending less
  return { arrow: '→', color: MUTED };
}

const spiky = (avg, median) => median > 0 && Math.abs(avg - median) / median > SPIKY;

const badge = (bg, color) => ({ marginLeft: 6, fontSize: 10, fontWeight: 700, padding: '1px 5px', borderRadius: 5, background: bg, color, letterSpacing: '.03em', verticalAlign: 'middle' });

function Row({ item, emphasise }) {
  const d = drift(item.avg12, item.avgAll);
  const pct = item.avg12VsBudgetPct;
  return (
    <tr style={emphasise ? { background: 'oklch(0.975 0.012 255)' } : undefined}>
      <td style={{ ...td, textAlign: 'left', fontWeight: emphasise ? 700 : 500 }}>
        {item.category}
        {spiky(item.avg12, item.median12) && <span title="A few big months pull the average well above the middle month" style={badge('oklch(0.95 0.05 60)', 'oklch(0.45 0.12 60)')}>spiky</span>}
        {item.activeMonths12 <= SPARSE && <span title="Few months with any spend, so the average is less reliable" style={badge('oklch(0.94 0.01 260)', MUTED)}>sparse</span>}
      </td>
      <td style={{ ...td, fontWeight: 600 }}>{fmtINR(item.avg12)}</td>
      <td style={td}>{fmtINR(item.median12)}</td>
      <td style={{ ...td, color: pct == null ? MUTED : pct > 0 ? 'oklch(0.55 0.14 25)' : 'oklch(0.5 0.11 150)' }}>
        {pct == null ? '—' : `${pct > 0 ? '+' : ''}${pct}%`}
      </td>
      <td style={td}>{fmtINR(item.avgAll)}</td>
      <td style={{ ...td, color: d.color, fontWeight: 700, width: 24 }} title={`last 12 months vs all-time (±${DRIFT * 100}%)`}>{d.arrow}</td>
    </tr>
  );
}

/**
 * Phase 3.2 — "what does a normal month cost me?" Per-category monthly average + median over
 * complete months (the in-progress month is excluded and named). Read-only: every number comes
 * straight from the endpoint; this only compares the two provided figures to flag drift/spiky/sparse.
 */
export default function CategoryAverages({ data, loading, error }) {
  if (error) return null;
  if (loading || !data) {
    return <div style={{ ...card, marginTop: 20, height: 120, animation: 'shimmer 1.2s infinite linear',
      background: 'linear-gradient(100deg, #fff 40%, oklch(0.97 0.004 260) 50%, #fff 60%)', backgroundSize: '460px 100%' }} />;
  }
  const { window12, windowAll, excludedPartialMonth, categories, investment } = data;
  if (!categories?.length) return null;

  return (
    <section style={{ ...card, marginTop: 20 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', flexWrap: 'wrap', gap: 8 }}>
        <div style={{ fontSize: 15, fontWeight: 700 }}>What a normal month costs</div>
        <div style={{ fontSize: 12, color: MUTED }}>
          From your last {window12.months} full months · all-time: {windowAll.months} months{excludedPartialMonth ? ` (${monthLabel(excludedPartialMonth)} not counted yet)` : ''}
        </div>
      </div>
      <div style={{ overflowX: 'auto', marginTop: 10 }}>
        <table style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead>
            <tr style={{ borderBottom: '1px solid oklch(0.92 0.004 260)' }}>
              <th style={{ ...th, textAlign: 'left' }}>Category</th>
              <th style={th} title="Average monthly spend over the last 12 complete months">12-month average</th>
              <th style={th} title="Half of the last 12 months were higher, half lower, so one-off spikes don't move it">Middle month</th>
              <th style={th} title="The 12-month average vs your budget for this category (— if it has no budget)">vs budget</th>
              <th style={th} title="Average over every complete month on record, not just the last 12">All-time</th>
              <th style={{ ...th, width: 24 }} title="Trend: recent 12 months vs all-time (↑ >10% higher, ↓ >10% lower, → steady)">Δ</th>
            </tr>
          </thead>
          <tbody>
            {categories.map((c) => <Row key={c.category} item={c} />)}
            {investment && (
              <>
                <tr><td colSpan={6} style={{ padding: '4px 10px', fontSize: 10.5, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, borderTop: '1px solid oklch(0.92 0.004 260)' }}>Investment · a target to raise, not a cost to cut</td></tr>
                <Row item={investment} emphasise />
              </>
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}
