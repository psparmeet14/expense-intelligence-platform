import { LineChart, Line, XAxis, YAxis, CartesianGrid, Tooltip, ReferenceLine, ResponsiveContainer } from 'recharts';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MUTED, card, shimmer } from '../lib/ui.js';

// Design's series colors: consumption dark slate, investment blue.
const SPENT = 'var(--spent)';
const INVEST = 'var(--invested)';

const MONTH_NAMES = ['', 'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
/** '2025-03' → "Mar '25" */
function monthShort(ym) {
  const [y, m] = ym.split('-').map(Number);
  return `${MONTH_NAMES[m]} '${String(y).slice(2)}`;
}

const legendRow = { display: 'flex', alignItems: 'center', gap: 7, fontSize: 13, fontWeight: 600 };
const legendSwatch = (color) => ({ width: 16, height: 3, borderRadius: 2, background: color });

const shimmerBlock = { ...shimmer, height: 250, marginTop: 16 };

export default function SpendTrend({ selectedMonth, data, loading, error }) {
  const points = data?.points ?? [];

  return (
    <div style={{ ...card, padding: '22px 24px 24px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 16, flexWrap: 'wrap' }}>
        <div>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em' }}>Spending trend</h2>
          <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>
            {points.length ? `${monthShort(points[0].month)} – ${monthShort(points[points.length - 1].month)}` : ''} · spent vs invested
          </div>
        </div>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={legendRow}><span style={legendSwatch(SPENT)} />Spent</div>
          <div style={legendRow}><span style={legendSwatch(INVEST)} />Invested</div>
        </div>
      </div>

      {loading && <div style={shimmerBlock} />}

      {!loading && error && (
        <div style={{ padding: '80px 0', textAlign: 'center', color: 'var(--over)', fontSize: 14, fontWeight: 600 }}>
          Could not load data — {String(error.message || error)}
        </div>
      )}

      {!loading && !error && points.length === 0 && (
        <div style={{ padding: '80px 0', textAlign: 'center', color: 'var(--muted)' }}>
          <div style={{ fontSize: 14, fontWeight: 600, color: 'var(--text)' }}>No trend history available</div>
        </div>
      )}

      {!loading && !error && points.length > 0 && (
        <>
          <div style={{ marginTop: 12, height: 250 }}>
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={points} margin={{ top: 8, right: 16, bottom: 0, left: 4 }}>
                <CartesianGrid vertical={false} stroke="var(--line)" />
                <XAxis
                  dataKey="month"
                  tickFormatter={monthShort}
                  interval={2}
                  tick={{ fontSize: 12, fill: MUTED, fontFamily: "'Public Sans',sans-serif" }}
                  axisLine={false}
                  tickLine={false}
                />
                <YAxis
                  tickFormatter={(v) => `₹${Math.round(v / 1000)}k`}
                  tick={{ fontSize: 12, fill: MUTED, fontFamily: "'Public Sans',sans-serif" }}
                  axisLine={false}
                  tickLine={false}
                  width={44}
                />
                <Tooltip
                  formatter={(value, name) => [fmtINR(value), name === 'totalSpent' ? 'Spent' : 'Invested']}
                  labelFormatter={monthLabel}
                  contentStyle={{ fontFamily: "'Public Sans',sans-serif", fontSize: 13, borderRadius: 8, border: '1px solid var(--edge)', background: 'var(--card)' }}
                  itemStyle={{ color: 'var(--text)' }}
                />
                {selectedMonth && (
                  <ReferenceLine x={selectedMonth} stroke="var(--muted)" strokeWidth={1.5} strokeDasharray="3 3" />
                )}
                <Line type="linear" dataKey="totalSpent" stroke={SPENT} strokeWidth={2} dot={false} activeDot={{ r: 4 }} isAnimationActive={false} />
                <Line type="linear" dataKey="totalInvested" stroke={INVEST} strokeWidth={2} dot={false} activeDot={{ r: 4 }} isAnimationActive={false} />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div style={{ marginTop: 8, textAlign: 'right', fontSize: 12, color: 'var(--muted)' }}>
            dashed line marks the selected month
          </div>
        </>
      )}
    </div>
  );
}
