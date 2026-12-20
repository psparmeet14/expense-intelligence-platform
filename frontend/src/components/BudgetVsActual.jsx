import { fmtDayMonth, fmtINR, inMonth, monthLabel } from '../lib/format.js';
import { useIsMobile } from '../lib/useIsMobile.js';

// Design's budget-status visual language
const GREEN = 'oklch(0.60 0.12 152)';
const RED = 'oklch(0.58 0.15 27)';
const GREEN_LIGHT = 'oklch(0.60 0.12 152 / 0.28)';   // light extension: expected by month-end
const RED_LIGHT = 'oklch(0.58 0.15 27 / 0.28)';
const MUTED = 'oklch(0.52 0.012 260)';
const chipBase = { display: 'inline-block', marginTop: 5, fontSize: 11, fontWeight: 600, padding: '2px 8px', borderRadius: 999, letterSpacing: '.03em' };
const chipGreen = { ...chipBase, color: 'oklch(0.46 0.11 152)', background: 'oklch(0.955 0.04 152)' };
const chipRed = { ...chipBase, color: 'oklch(0.5 0.14 27)', background: 'oklch(0.955 0.05 27)' };

const GOOD = new Set(['UNDER', 'MET']);

/** Complete month, e.g. "₹1,800 under" — pure formatting of the API's status+delta. */
function chipText(item) {
  const abs = fmtINR(Math.abs(item.delta));
  switch (item.status) {
    case 'UNDER': return `${abs} under`;
    case 'OVER': return `${abs} over`;
    case 'MET': return item.delta > 0 ? `Target met · ${abs} ahead` : 'Target met';
    case 'SHORT': return `${abs} short`;
    default: return item.status;
  }
}

/** Current month: where the category is heading by month-end (projectedStatus + projectedActual). */
function paceText(item) {
  if (Number(item.projectedActual) === 0) return 'Nothing yet';   // no pace to speak of
  const to = fmtINR(item.projectedActual);
  switch (item.projectedStatus) {
    case 'UNDER':
    case 'MET': return `On track · heading for ${to}`;
    case 'OVER': return `Heading over · ${to}`;
    case 'SHORT': return `Heading short · ${to}`;
    default: return to;
  }
}

function Row({ item, partial, onSelect, mobile }) {
  // Partial month: color by projected status ("on pace to breach?"); the solid
  // fill is spend-to-date, the faded extension is the projected month-end.
  const status = partial ? item.projectedStatus : item.status;
  const good = GOOD.has(status);
  const color = good ? GREEN : RED;
  const colorLight = good ? GREEN_LIGHT : RED_LIGHT;

  const projected = partial ? item.projectedActual : item.actual;
  const scaleMax = Math.max(item.budget, item.actual, projected) * 1.08 || 1;
  const actualPct = Math.min(100, (item.actual / scaleMax) * 100);
  const projectedPct = Math.min(100, (projected / scaleMax) * 100);
  const budgetPct = Math.min(100, (item.budget / scaleMax) * 100);

  const category = (
    <div>
      <div style={{ fontSize: 14.5, fontWeight: 600 }}>{item.category}</div>
      {/* Phase 13.3: a fixed category's budget is a monthly commitment, not a limit. */}
      {(item.goalType === 'target' || item.commitment) && (
        <div style={{ fontSize: 11, color: 'oklch(0.5 0.13 255)', fontWeight: 600, marginTop: 1 }}>
          {item.goalType === 'target' ? (item.commitment ? 'commitment · target' : 'investment · target') : 'commitment'}
        </div>
      )}
      {/* Phase 13.3 review: what set-asides paid was planned for, so the server leaves it out. */}
      {Number(item.fromSetAsides) > 0 && (
        <div style={{ fontSize: 11, color: 'oklch(0.55 0.012 260)', marginTop: 1 }}>
          {fmtINR(Number(item.fromSetAsides))} paid from set-asides not counted
        </div>
      )}
    </div>
  );
  const bar = (
    <div style={{ flex: mobile ? undefined : 1, position: 'relative', height: 22, ...(mobile ? { width: '100%' } : null) }}>
      {/* clipped rounded track so the segments compose to a rounded bar */}
      <div style={{ position: 'absolute', inset: 0, borderRadius: 6, overflow: 'hidden', background: 'oklch(0.945 0.004 260)' }}>
        {partial && (
          <div style={{ position: 'absolute', left: 0, top: 0, bottom: 0, width: `${projectedPct}%`, background: colorLight, transition: 'width .3s ease' }} />
        )}
        <div style={{ position: 'absolute', left: 0, top: 0, bottom: 0, width: `${actualPct}%`, background: color, transition: 'width .3s ease' }} />
      </div>
      <div style={{ position: 'absolute', top: -3, bottom: -3, left: `${budgetPct}%`, width: 2, background: 'oklch(0.34 0.01 260)', borderRadius: 1 }} />
    </div>
  );
  const amounts = (
    <div style={{ fontSize: mobile ? 13 : 14.5, fontWeight: 600, letterSpacing: '-0.01em' }}>
      {fmtINR(item.actual)}
      {partial && <span style={{ color: 'oklch(0.62 0.012 260)', fontWeight: 400, fontSize: 12 }}> so far</span>}
      <span style={{ color: 'oklch(0.62 0.012 260)', fontWeight: 400 }}> / {fmtINR(item.budget)}</span>
    </div>
  );
  const chip = partial
    ? <div style={good ? chipGreen : chipRed}>{paceText(item)}</div>
    : <div style={GOOD.has(item.status) ? chipGreen : chipRed}>{chipText(item)}</div>;

  const base = { padding: '11px 0', width: '100%', border: 'none', borderBottom: '1px solid oklch(0.955 0.003 260)', background: 'none', cursor: 'pointer', textAlign: 'left', font: 'inherit', color: 'inherit' };

  if (mobile) {
    // Stacked: name+chip / full-width bar / amounts. No hover handlers — a tap
    // would leave the hover background stuck after the drawer closes (iOS).
    return (
      <button type="button" onClick={() => onSelect(item.category, item.goalType)}
              title={`View ${item.category} transactions`}
              style={{ ...base, display: 'flex', flexDirection: 'column', alignItems: 'stretch', gap: 7, padding: '13px 0' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 10 }}>
          {category}
          <div style={{ flex: 'none' }}>{chip}</div>
        </div>
        {bar}
        {amounts}
      </button>
    );
  }
  return (
    <button
      type="button"
      onClick={() => onSelect(item.category, item.goalType)}
      title={`View ${item.category} transactions`}
      style={{ ...base, display: 'flex', alignItems: 'center', gap: 18 }}
      onMouseEnter={(e) => { e.currentTarget.style.background = 'oklch(0.975 0.004 260)'; }}
      onMouseLeave={(e) => { e.currentTarget.style.background = 'none'; }}
    >
      <div style={{ width: 150, flex: 'none' }}>{category}</div>
      {bar}
      <div style={{ width: 196, flex: 'none', textAlign: 'right' }}>
        {amounts}
        {chip}
      </div>
    </button>
  );
}

const shimmer = {
  height: 44,
  borderRadius: 8,
  marginBottom: 10,
  background: 'linear-gradient(90deg,oklch(0.94 0.004 260) 25%,oklch(0.965 0.004 260) 37%,oklch(0.94 0.004 260) 63%)',
  backgroundSize: '900px 100%',
  animation: 'shimmer 1.4s infinite linear',
};

export default function BudgetVsActual({ month, data, loading, error, onSelectRow }) {
  const label = monthLabel(month);
  const select = onSelectRow ?? (() => {});
  const mobile = useIsMobile();
  return (
    <div style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 14, padding: mobile ? '18px 16px' : '22px 24px 24px', marginBottom: 20, boxShadow: '0 1px 2px oklch(0.6 0.01 260 / 0.04)' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 16, marginBottom: 4, flexWrap: 'wrap' }}>
        <div>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em' }}>Spending vs budget — {label}</h2>
        </div>
        <div style={{ fontSize: 12.5, color: MUTED, textAlign: mobile ? 'left' : 'right', maxWidth: 300 }}>
          {data && data.partialMonth
            ? 'Dark = spent so far · light = expected by month-end · line = budget'
            : 'Bar = spent · line = budget'}
        </div>
      </div>

      {loading && (
        <div style={{ paddingTop: 14 }}>
          <div style={shimmer} /><div style={shimmer} /><div style={{ ...shimmer, marginBottom: 0 }} />
        </div>
      )}

      {!loading && error && (
        <div style={{ padding: '44px 0', textAlign: 'center', color: 'oklch(0.5 0.14 27)', fontSize: 14, fontWeight: 600 }}>
          Could not load data — {String(error.message || error)}
        </div>
      )}

      {!loading && !error && data && data.items.length === 0 && (
        <div style={{ padding: '44px 0', textAlign: 'center', color: 'oklch(0.6 0.012 260)' }}>
          <div style={{ width: 34, height: 34, borderRadius: '50%', border: '2px dashed oklch(0.82 0.008 260)', margin: '0 auto 12px' }} />
          <div style={{ fontSize: 14, fontWeight: 600, color: 'oklch(0.42 0.01 260)' }}>No budget data for {label}</div>
          <div style={{ fontSize: 13, marginTop: 3 }}>Nothing was recorded for this period.</div>
        </div>
      )}

      {!loading && !error && data && data.items.length > 0 && (
        <>
          {data.partialMonth && (
            <div style={{ margin: '14px 0 4px', padding: '10px 14px', background: 'oklch(0.97 0.015 255)', border: '1px solid oklch(0.9 0.02 255)', borderRadius: 9, fontSize: 13, color: 'oklch(0.42 0.04 255)', lineHeight: 1.5 }}>
              {data.behind && data.lastEntry && !inMonth(data.lastEntry, data.month)
                ? <><strong style={{ fontWeight: 700 }}>{label}: no everyday spending recorded yet.</strong> Fixed costs like rent, bills and investment count once, as paid.</>
                : <><strong style={{ fontWeight: 700 }}>{label} so far ({data.behind && data.lastEntry ? `to ${fmtDayMonth(data.lastEntry)}` : `day ${data.daysElapsed} of ${data.daysInMonth}`}).</strong> Colours show where each category is heading by month-end at your current pace; fixed costs like rent, bills and investment count once, as paid.</>}
            </div>
          )}
          <div style={{ marginTop: 16, display: 'flex', flexDirection: 'column', gap: 2 }}>
            {data.items.map((item) => <Row key={item.category} item={item} partial={data.partialMonth} onSelect={select} mobile={mobile} />)}
          </div>
        </>
      )}
    </div>
  );
}
