import { LineChart, Line, XAxis, YAxis, CartesianGrid, Tooltip, ReferenceLine, ResponsiveContainer } from 'recharts';
import { fmtINR, monthLabel } from '../lib/format.js';

// Design's series colors: consumption dark slate, investment blue.
const SPENT = 'oklch(0.44 0.03 260)';
const INVEST = 'oklch(0.55 0.14 255)';
const MUTED = 'oklch(0.52 0.012 260)';

const MONTH_NAMES = ['', 'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
/** '2025-03' → "Mar '25" */
function monthShort(ym) {
  const [y, m] = ym.split('-').map(Number);
  return `${MONTH_NAMES[m]} '${String(y).slice(2)}`;
}

const legendRow = { display: 'flex', alignItems: 'center', gap: 7, fontSize: 12.5, fontWeight: 600 };
const legendSwatch = (color) => ({ width: 16, height: 3, borderRadius: 2, background: color });

const shimmerBlock = {
  height: 250,
  marginTop: 16,
  borderRadius: 10,
  background: 'linear-gradient(90deg,oklch(0.94 0.004 260) 25%,oklch(0.965 0.004 260) 37%,oklch(0.94 0.004 260) 63%)',
  backgroundSize: '900px 100%',
  animation: 'shimmer 1.4s infinite linear',
};

export default function SpendTrend({ selectedMonth, data, loading, error }) {
  const points = data?.points ?? [];

  return (
    <div style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 14, padding: '22px 24px 24px', boxShadow: '0 1px 2px oklch(0.6 0.01 260 / 0.04)' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 16, flexWrap: 'wrap' }}>
        <div>
          <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.1em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' }}>View 3</div>
          <h2 style={{ margin: '3px 0 0', fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em' }}>Spending trend</h2>
          <div style={{ fontSize: 12.5, color: MUTED, marginTop: 2 }}>
            {points.length ? `${monthShort(points[0].month)} – ${monthShort(points[points.length - 1].month)}` : ''} · consumption vs investment
          </div>
        </div>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={legendRow}><span style={legendSwatch(SPENT)} />Spent</div>
          <div style={{ ...legendRow, color: INVEST }}><span style={legendSwatch(INVEST)} />Invested</div>
        </div>
      </div>

      {loading && <div style={shimmerBlock} />}

      {!loading && error && (
        <div style={{ padding: '80px 0', textAlign: 'center', color: 'oklch(0.5 0.14 27)', fontSize: 14, fontWeight: 600 }}>
          Could not load data — {String(error.message || error)}
        </div>
      )}

      {!loading && !error && points.length === 0 && (
        <div style={{ padding: '80px 0', textAlign: 'center', color: 'oklch(0.6 0.012 260)' }}>
          <div style={{ fontSize: 14, fontWeight: 600, color: 'oklch(0.42 0.01 260)' }}>No trend history available</div>
        </div>
      )}

      {!loading && !error && points.length > 0 && (
        <>
          <div style={{ marginTop: 12, height: 250 }}>
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={points} margin={{ top: 8, right: 16, bottom: 0, left: 4 }}>
                <CartesianGrid vertical={false} stroke="oklch(0.93 0.004 260)" />
                <XAxis
                  dataKey="month"
                  tickFormatter={monthShort}
                  interval={2}
                  tick={{ fontSize: 10.5, fill: MUTED, fontFamily: "'Public Sans',sans-serif" }}
                  axisLine={false}
                  tickLine={false}
                />
                <YAxis
                  tickFormatter={(v) => `₹${Math.round(v / 1000)}k`}
                  tick={{ fontSize: 10.5, fill: MUTED, fontFamily: "'Public Sans',sans-serif" }}
                  axisLine={false}
                  tickLine={false}
                  width={44}
                />
                <Tooltip
                  formatter={(value, name) => [fmtINR(value), name === 'totalSpent' ? 'Spent' : 'Invested']}
                  labelFormatter={monthLabel}
                  contentStyle={{ fontFamily: "'Public Sans',sans-serif", fontSize: 12.5, borderRadius: 8, border: '1px solid oklch(0.9 0.004 260)' }}
                />
                {selectedMonth && (
                  <ReferenceLine x={selectedMonth} stroke="oklch(0.78 0.03 255)" strokeWidth={1.5} strokeDasharray="3 3" />
                )}
                <Line type="linear" dataKey="totalSpent" stroke={SPENT} strokeWidth={2} dot={false} activeDot={{ r: 4 }} isAnimationActive={false} />
                <Line type="linear" dataKey="totalInvested" stroke={INVEST} strokeWidth={2} dot={false} activeDot={{ r: 4 }} isAnimationActive={false} />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div style={{ marginTop: 8, textAlign: 'right', fontSize: 11.5, color: 'oklch(0.58 0.012 260)' }}>
            dashed line marks the selected month
          </div>
        </>
      )}
    </div>
  );
}
