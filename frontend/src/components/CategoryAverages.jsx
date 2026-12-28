import { fmtINR, monthLabel } from '../lib/format.js';
import { MUTED, card, shimmer, tag } from '../lib/ui.js';

const th = { textAlign: 'right', fontSize: 12, fontWeight: 600, letterSpacing: '.04em', textTransform: 'uppercase', color: MUTED, padding: '6px 10px', whiteSpace: 'nowrap' };
const td = { textAlign: 'right', fontSize: 14, padding: '7px 10px', fontFeatureSettings: "'tnum' 1" };

const DRIFT = 0.10;   // ±10% avg12 vs all-time → the category is trending
const SPIKY = 0.25;   // |mean−median|/median → one-off spikes distort the mean
const SPARSE = 3;     // ≤ this many active months in 12 → don't over-trust the average

/** avg12 vs all-time: ↑ growing, ↓ shrinking, → steady (within ±10%). */
function drift(avg12, avgAll) {
  if (!avgAll) return { arrow: '→', color: MUTED };
  const d = (avg12 - avgAll) / avgAll;
  if (d > DRIFT) return { arrow: '↑', color: 'var(--over)' };   // spending more
  if (d < -DRIFT) return { arrow: '↓', color: 'var(--left-text)' }; // spending less
  return { arrow: '→', color: MUTED };
}

const spiky = (avg, median) => median > 0 && Math.abs(avg - median) / median > SPIKY;

const badge = (kind) => ({ ...tag(kind), marginLeft: 6, verticalAlign: 'middle' });

function Row({ item, emphasise }) {
  const d = drift(item.avg12, item.avgAll);
  const pct = item.avg12VsBudgetPct;
  return (
    <tr style={emphasise ? { background: 'var(--quiet)' } : undefined}>
      <td style={{ ...td, textAlign: 'left', fontWeight: emphasise ? 700 : 500 }}>
        {item.category}
        {spiky(item.avg12, item.median12) && <span title="A few big months pull the average well above the middle month" style={badge('heading')}>spiky</span>}
        {item.activeMonths12 <= SPARSE && <span title="Few months with any spend, so the average is less reliable" style={badge()}>sparse</span>}
      </td>
      <td style={{ ...td, fontWeight: 600 }}>{fmtINR(item.avg12)}</td>
      <td style={td}>{fmtINR(item.median12)}</td>
      <td style={{ ...td, color: pct == null ? MUTED : pct > 0 ? 'var(--over)' : 'var(--left-text)' }}>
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
    return <div style={{ ...shimmer, borderRadius: 12, marginTop: 20, height: 120 }} />;
  }
  const { window12, windowAll, excludedPartialMonth, categories, investment } = data;
  if (!categories?.length) return null;

  return (
    <section style={{ ...card, marginTop: 20 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', flexWrap: 'wrap', gap: 8 }}>
        <div style={{ fontSize: 16, fontWeight: 700 }}>What a normal month costs</div>
        <div style={{ fontSize: 12, color: MUTED }}>
          From your last {window12.months} full months · all-time: {windowAll.months} months{excludedPartialMonth ? ` (${monthLabel(excludedPartialMonth)} not counted yet)` : ''}
        </div>
      </div>
      <div style={{ overflowX: 'auto', marginTop: 10 }}>
        <table style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead>
            <tr style={{ borderBottom: '1px solid var(--line)' }}>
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
                <tr><td colSpan={6} style={{ padding: '4px 10px', fontSize: 12, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, borderTop: '1px solid var(--line)' }}>Investment · a target to raise, not a cost to cut</td></tr>
                <Row item={investment} emphasise />
              </>
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}
