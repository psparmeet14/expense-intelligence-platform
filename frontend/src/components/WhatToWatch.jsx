import { useApi } from '../api/useApi.js';
import { isCurrentMonth } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };

export const SEVERITY = {
  alert: { border: 'oklch(0.85 0.05 25)', bg: 'oklch(0.98 0.02 25)' },
  warn: { border: 'oklch(0.88 0.05 75)', bg: 'oklch(0.98 0.02 75)' },
  info: { border: 'oklch(0.9 0.006 260)', bg: '#fff' },
};

/** Plain labels for the insight types; the codes themselves are internal. */
const LABEL = {
  BUDGET_BREACH: 'Budget',
  DRIFT: 'Above your average',
  SAVINGS_GAP: 'Savings',
  SUBSCRIPTION_CREEP: 'Recurring spending',
};

/** The savings item quotes a rate of the salary, so it hides with it; spending items don't. */
export function insightText(it, salaryHidden) {
  return salaryHidden && it.type === 'SAVINGS_GAP' ? 'Hidden with your salary' : it.title;
}

/**
 * What to watch (Phase 7, on Insights since 13.2): every insight for a month, most urgent first
 * as the server orders them. No month means the current one.
 */
export default function WhatToWatch({ month, refreshKey = 0 }) {
  const { data } = useApi(`/api/advisor/insights${month ? `?month=${month}` : ''}`, refreshKey);
  const { salaryHidden } = usePrivacy();
  if (!data) return null;
  const current = !month || isCurrentMonth(month);
  return (
    <section aria-label="What to watch">
      <h2 style={{ margin: '0 0 12px', fontSize: 18, fontWeight: 700 }}>What to watch</h2>
      {data.length === 0 ? (
        <div style={{ ...card, color: MUTED }}>{current ? "Nothing flagged — you're on track this month." : 'Nothing was flagged this month.'}</div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          {data.map((it, i) => {
            const s = SEVERITY[it.severity] || SEVERITY.info;
            return (
              <div key={i} style={{ border: `1px solid ${s.border}`, background: s.bg, borderRadius: 10, padding: '12px 14px' }}>
                <div style={{ fontSize: 11, fontWeight: 700, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED }}>
                  {LABEL[it.type] ?? 'Worth a look'}
                </div>
                <div style={{ fontSize: 14, marginTop: 3 }}>{insightText(it, salaryHidden)}</div>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}
