import { useState } from 'react';
import { fmtDayMonth, fmtINR, fmtOver, inMonth, monthLabel } from '../lib/format.js';
import { LINE, MUTED, RED, card, heading, shimmer, tag } from '../lib/ui.js';

/** The label for what the server says a line needs (`attention`). A line that's fine has none. */
const LABEL = {
  OVER: (item) => ['over', `Over by ${fmtOver(-item.delta)}`],
  SHORT: (item) => ['heading', `Short by ${fmtOver(-item.delta)}`],
  HEADING_OVER: () => ['heading', 'Heading over'],
};

const plainRow = { display: 'block', width: '100%', padding: '10px 0', border: 'none', background: 'none', cursor: 'pointer', textAlign: 'left' };
const list = { listStyle: 'none', margin: 0, padding: 0, display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(300px, 100%), 1fr))', columnGap: 36 };
const note = { fontSize: 13, color: MUTED, marginTop: 4 };

/** Used of the whole budget. Past it, the bar is just full: by how much is written next to it. */
function Used({ used, of, color, rest = 'var(--track)' }) {
  const pct = of > 0 ? Math.min(100, (used / of) * 100) : used > 0 ? 100 : 0;
  return (
    <span style={{ display: 'block', height: 8, marginTop: 6, borderRadius: 99, overflow: 'hidden', background: rest }}>
      <span style={{ display: 'block', height: '100%', width: `${pct}%`, borderRadius: 99, background: color }} />
    </span>
  );
}

const Of = ({ amount, of, paid }) => (
  <span style={{ marginLeft: 'auto', fontSize: 14, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>
    <strong style={{ fontWeight: 600 }}>{fmtINR(amount)}</strong><span style={{ color: MUTED }}> of {fmtINR(of)}{paid && ' paid'}</span>
  </span>
);

const lineOne = { display: 'flex', flexWrap: 'wrap', alignItems: 'baseline', gap: '2px 8px' };

function Row({ item, onSelect }) {
  const [kind, label] = LABEL[item.attention]?.(item) ?? [];
  const actual = Number(item.actual);
  const color = kind ? `var(--${kind})` : item.goalType === 'target' ? 'var(--invested)' : 'var(--spent)';
  return (
    <li>
      <button type="button" onClick={() => onSelect(item.category, item.goalType)} title={`View ${item.category} transactions`} style={plainRow}>
        <span style={lineOne}>
          <span style={{ fontSize: 14, fontWeight: 600 }}>{item.category}</span>
          {label && <span style={tag(kind)}>{label}</span>}
          <Of amount={actual} of={Number(item.budget)} />
        </span>
        <Used used={actual} of={Number(item.budget)} color={color} rest={item.attention === 'HEADING_OVER' ? 'var(--heading-bg)' : undefined} />
        {/* A finished month, and a fixed cost, have no pace: what's expected is what's there. */}
        {kind && Number(item.projectedActual) > actual && (
          <span style={{ ...note, display: 'block' }}>At this pace, about {fmtOver(item.projectedActual)} by month-end.</span>
        )}
        {/* Phase 13.3 review: what set-asides paid was planned for, so the server leaves it out. */}
        {Number(item.fromSetAsides) > 0 && (
          <span style={{ ...note, display: 'block' }}>{fmtINR(Number(item.fromSetAsides))} paid from set-asides not counted</span>
        )}
      </button>
    </li>
  );
}

/** Every commitment behind one row, paid of total as the server counts it. */
function CommitmentsRow({ totals, items, onSelect }) {
  const [open, setOpen] = useState(false);
  return (
    <div style={{ borderTop: LINE, marginTop: 6 }}>
      <button type="button" onClick={() => setOpen(!open)} aria-expanded={open} style={plainRow}>
        <span style={lineOne}>
          <span style={{ fontSize: 14, fontWeight: 600 }}>Commitments <span aria-hidden="true" style={{ color: MUTED }}>{open ? '▴' : '▾'}</span></span>
          <Of amount={Number(totals.paid)} of={Number(totals.total)} paid />
        </span>
        <Used used={Number(totals.paid)} of={Number(totals.total)} color="var(--spent)" />
      </button>
      {open && <ul style={{ ...list, padding: '0 0 0 14px' }}>{items.map((item) => <Row key={item.category} item={item} onSelect={onSelect} />)}</ul>}
    </div>
  );
}

const loadingRow = { ...shimmer, height: 34, marginBottom: 10 };

/**
 * The month against its budgets (Phase 14): what needs you first, in the server's order and in colour, then
 * the everyday categories, quietly, then the commitments in one row. A commitment that went over, or an
 * investment missed in a finished month, is with the problems too, so the fold never hides one.
 */
export default function BudgetVsActual({ month, data, loading, error, onSelectRow }) {
  const label = monthLabel(month);
  const select = onSelectRow ?? (() => {});
  const items = data?.items ?? [];
  const problems = items.filter((i) => i.attention);
  const fine = items.filter((i) => !i.attention && !i.commitment);
  const noneYet = data?.behind && data.lastEntry && !inMonth(data.lastEntry, data.month);

  return (
    <section aria-label="Spending vs budget" style={{ ...card, marginBottom: 20 }}>
      <h2 style={heading}>Spending vs budget — {label}</h2>

      {loading && <div style={{ paddingTop: 14 }}><div style={loadingRow} /><div style={loadingRow} /><div style={{ ...loadingRow, marginBottom: 0 }} /></div>}

      {!loading && error && (
        <div style={{ padding: '44px 0', textAlign: 'center', color: RED, fontSize: 14, fontWeight: 600 }}>
          Could not load data — {String(error.message || error)}
        </div>
      )}

      {!loading && !error && data && items.length === 0 && (
        <div style={{ padding: '44px 0', textAlign: 'center', color: MUTED }}>
          <div style={{ width: 34, height: 34, borderRadius: '50%', border: '2px dashed var(--edge)', margin: '0 auto 12px' }} />
          <div style={{ fontSize: 14, fontWeight: 600, color: 'var(--text)' }}>No budget data for {label}</div>
          <div style={{ fontSize: 13, marginTop: 3 }}>Nothing was recorded for this period.</div>
        </div>
      )}

      {!loading && !error && items.length > 0 && (
        <>
          <div style={{ ...note, marginBottom: 6 }}>
            {data.partialMonth && (noneYet ? 'No everyday spending recorded yet. '
              : data.behind && data.lastEntry ? `So far, to ${fmtDayMonth(data.lastEntry)}. ` : `Day ${data.daysElapsed} of ${data.daysInMonth}. `)}
            A full bar is the whole budget.
          </div>
          {problems.length > 0 && <ul style={list}>{problems.map((item) => <Row key={item.category} item={item} onSelect={select} />)}</ul>}
          {fine.length > 0 && (
            <ul style={{ ...list, ...(problems.length > 0 ? { borderTop: LINE, marginTop: 6, paddingTop: 2 } : null) }}>
              {fine.map((item) => <Row key={item.category} item={item} onSelect={select} />)}
            </ul>
          )}
          {data.commitments && <CommitmentsRow key={month} totals={data.commitments} items={items.filter((i) => i.commitment)} onSelect={select} />}
        </>
      )}
    </section>
  );
}
