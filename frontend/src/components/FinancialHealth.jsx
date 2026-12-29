import { useApi } from '../api/useApi.js';
import { fmtINR } from '../lib/format.js';
import { usePrivacy } from '../lib/privacy.jsx';
import { MUTED, card } from '../lib/ui.js';

const cardLabel = { fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'var(--muted)' };

/** Up to one decimal, as the server sends it (19.6%, 20%) — rounding 19.6 to "20%" would read as the target. */
export function pct(v) { return v == null ? '—' : `${Number(Number(v).toFixed(1))}%`; }

/**
 * Financial health (Phase 7, on Insights since 13.2): savings rate, emergency fund, essential vs
 * discretionary — every figure from /api/advisor/health. `refreshKey` re-fetches after a save.
 */
export default function FinancialHealth({ refreshKey = 0 }) {
  const { data, loading } = useApi('/api/advisor/health', refreshKey);
  const { salaryHidden } = usePrivacy();
  if (loading) return <div style={{ ...card, color: MUTED }}>Loading your financial health…</div>;
  const s = data?.savings;
  const recap = data?.spending;
  const stat = (title, value, sub) => (
    <div style={card}>
      <div style={cardLabel}>{title}</div>
      <div style={{ fontSize: 22, fontWeight: 700, marginTop: 6 }}>{value}</div>
      {sub && <div style={{ fontSize: 13, color: MUTED, marginTop: 2 }}>{sub}</div>}
    </div>
  );
  const essential = recap?.essentialTotal ?? 0;
  const discretionary = recap?.discretionaryTotal ?? 0;
  const total = Number(essential) + Number(discretionary);
  const essPct = total > 0 ? Math.round((Number(essential) / total) * 100) : 0;

  return (
    <section aria-label="Financial health">
      <h2 style={{ margin: '0 0 12px', fontSize: 18, fontWeight: 700 }}>Financial health</h2>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 14 }}>
        {s?.profileComplete
          ? stat(s.windowMonths ? `Savings rate · last ${s.windowMonths} ${s.windowMonths === 1 ? 'month' : 'months'}` : 'Savings rate',
              salaryHidden ? '•••' : pct(s.actualSavingsRatePct),
              salaryHidden ? 'hidden with your salary'
                : `investments count as kept · target ${pct(s.targetSavingsRatePct)}${s.benchmarkRatePct != null ? ` · guideline ~${pct(s.benchmarkRatePct)}` : ''}`)
          : stat('Savings rate', '—', 'set your salary on Plan')}
        {stat('Emergency fund', s?.emergencyFundMonths != null ? `${Number(s.emergencyFundMonths).toFixed(1)} mo` : '—',
          s?.emergencyFundMonths != null ? 'of essential spending covered' : 'add liquid savings to see this')}
        {stat('Essential vs discretionary', total > 0 ? `${essPct}% / ${100 - essPct}%` : '—',
          total > 0 ? `${fmtINR(essential)} essential · ${fmtINR(discretionary)} discretionary` : 'last 6 months')}
      </div>
      <div style={{ fontSize: 12, color: MUTED, marginTop: 10 }}>
        Guidance from your own recorded data — rules of thumb, not professional financial advice.
      </div>
    </section>
  );
}
