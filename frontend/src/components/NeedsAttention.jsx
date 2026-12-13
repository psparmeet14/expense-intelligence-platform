import { usePrivacy } from '../lib/privacy.jsx';
import { SEVERITY, insightText } from './WhatToWatch.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '14px 16px' };
export const SHOWN = 3;

/**
 * Home's "Needs attention" (Phase 13.2): the first three of this month's insights, in the order
 * the server sends them (most urgent first). A category item opens its transactions; the others
 * open Insights, where every item is listed.
 */
export default function NeedsAttention({ insights, onOpenCategory, onSeeAll }) {
  const { salaryHidden } = usePrivacy();
  if (!insights) return null;
  const shown = insights.slice(0, SHOWN);

  return (
    <section aria-label="Needs attention" style={card}>
      <h2 style={{ margin: '0 0 8px', fontSize: 16, fontWeight: 700 }}>Needs attention</h2>
      {shown.length === 0 ? (
        <div style={{ fontSize: 14, color: MUTED }}>Nothing needs attention — every category is on track.</div>
      ) : (
        <ul style={{ listStyle: 'none', margin: 0, padding: 0, display: 'flex', flexDirection: 'column', gap: 6 }}>
          {shown.map((it, i) => {
            const s = SEVERITY[it.severity] || SEVERITY.info;
            const category = it.figures?.category;
            return (
              <li key={i}>
                <button type="button" onClick={() => (category ? onOpenCategory(category) : onSeeAll())}
                        style={{ width: '100%', textAlign: 'left', cursor: 'pointer', font: 'inherit', fontSize: 13.5, lineHeight: 1.4,
                                 color: 'oklch(0.28 0.01 260)', border: `1px solid ${s.border}`, background: s.bg,
                                 borderRadius: 9, padding: '8px 10px', display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                  <span>{insightText(it, salaryHidden)}</span>
                  <span aria-hidden="true" style={{ color: MUTED }}>›</span>
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {insights.length > SHOWN && (
        <button type="button" onClick={onSeeAll}
                style={{ marginTop: 10, padding: 0, border: 'none', background: 'none', cursor: 'pointer',
                         fontSize: 13.5, fontWeight: 600, color: 'oklch(0.45 0.1 255)' }}>
          See all ({insights.length})
        </button>
      )}
    </section>
  );
}
