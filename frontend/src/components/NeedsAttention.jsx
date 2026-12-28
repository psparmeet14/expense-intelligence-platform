import { fmtINR, fmtOver } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';
import { LINE, MUTED, card, linkButton, tag } from '../lib/ui.js';

export const SHOWN = 3;

/** An insight as a name, a label and one line. The amounts are the server's; this only words them. */
function describe({ type, title, figures: f = {} }, salaryHidden) {
  if (type === 'BUDGET_BREACH' && f.actual != null) {
    const over = f.over != null;
    // A fixed cost isn't on a pace: what's paid is the month's amount.
    const pace = Number(f.projected) > Number(f.actual) ? ` At this pace, about ${fmtOver(f.projected)} by month-end.` : '';
    return { name: f.category, label: over ? `Over by ${fmtOver(f.over)}` : 'Heading over', kind: over ? 'over' : 'heading',
             line: `${fmtINR(Number(f.actual))} of ${fmtINR(Number(f.budget))}.${pace}` };
  }
  if (type === 'DRIFT' && f.actual != null) {
    return { name: f.category, label: 'Above your average', line: `${fmtINR(Number(f.actual))} so far. Your average month is ${fmtINR(Number(f.avg12))}.` };
  }
  if (type === 'SAVINGS_GAP') {
    return salaryHidden ? { name: 'Savings', line: 'Hidden with your salary' } : { name: 'Savings', label: 'Below your target', line: title };
  }
  if (type === 'SUBSCRIPTION_CREEP') return { name: 'Recurring spending', label: 'Gone up', line: title };
  return { name: f.category ?? 'Worth a look', line: title };
}

/**
 * Home's "Needs attention" (Phase 13.2): the first three of this month's insights, in the order
 * the server sends them (most urgent first). A category item opens its transactions; the others
 * open Insights, where every item is listed. Phase 14: red is over already, amber is heading there, and
 * nothing else is coloured.
 */
export default function NeedsAttention({ insights, onOpenCategory, onSeeAll }) {
  const { salaryHidden } = usePrivacy();
  if (!insights) return null;

  return (
    <section aria-label="Needs attention" style={{ ...card, padding: '14px 16px 6px' }}>
      <h2 style={{ margin: '0 0 4px', fontSize: 16, fontWeight: 700 }}>Needs attention</h2>
      {insights.length === 0 ? (
        <div style={{ fontSize: 14, color: MUTED, padding: '2px 0 8px' }}>Nothing needs attention — every category is on track.</div>
      ) : (
        <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
          {insights.slice(0, SHOWN).map((it, i) => {
            const { name, label, kind, line } = describe(it, salaryHidden);
            const category = it.figures?.category;
            return (
              <li key={i} style={{ borderTop: i ? LINE : 'none' }}>
                <button type="button" onClick={() => (category ? onOpenCategory(category) : onSeeAll())}
                        style={{ width: '100%', display: 'flex', alignItems: 'center', gap: 10, padding: '9px 0', textAlign: 'left',
                                 border: 'none', background: 'none', cursor: 'pointer', lineHeight: 1.4 }}>
                  <span style={{ flex: 1, minWidth: 0 }}>
                    <span style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '2px 8px', fontSize: 14, fontWeight: 600 }}>
                      {name}{label && <> <span style={tag(kind)}>{label}</span></>}
                    </span>
                    <span style={{ display: 'block', fontSize: 13, color: MUTED, marginTop: 2 }}>{line}</span>
                  </span>
                  <span aria-hidden="true" style={{ fontSize: 18, color: MUTED }}>›</span>
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {insights.length > SHOWN && (
        <button type="button" onClick={onSeeAll} style={{ ...linkButton, padding: '4px 0 10px' }}>See all ({insights.length})</button>
      )}
    </section>
  );
}
