import { useApi } from '../api/useApi.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK } from '../lib/privacy.jsx';
import { MUTED, card } from '../lib/ui.js';
import { pct } from './FinancialHealth.jsx';

const Part = ({ title, children }) => (
  <div style={{ marginTop: 14 }}>
    <h3 style={{ margin: '0 0 2px', fontSize: 14, fontWeight: 700 }}>{title}</h3>
    {children}
  </div>
);
/** The sum itself, with your figures in it. */
const Sum = ({ children }) => <div style={{ margin: '4px 0', fontWeight: 600, fontVariantNumeric: 'tabular-nums' }}>{children}</div>;

/**
 * How each Financial health figure is worked out, with the figures it's made from. All of them are the
 * server's; nothing is worked out again here. A figure that needs something not set yet says what.
 */
export default function HealthExplained({ id, savings: s, spending, essPct, salaryHidden, refreshKey }) {
  const { data: profile } = useApi('/api/profile', refreshKey);
  const essentialAvg = fmtINR(Number(s?.essentialAvgMonthly ?? 0));
  const salary = salaryHidden ? MASK : fmtINR(Number(s?.incomeUsed ?? 0));
  const { from, to } = spending ?? {};
  const rows = spending?.byCategory ?? [];
  const list = (nature) => rows.filter((r) => r.nature === nature).map((r) => `${r.category} ${fmtINR(Number(r.total))}`).join(', ');
  const inBoth = rows.some((r) => r.nature === 'essential' && rows.some((o) => o.category === r.category && o.nature === 'discretionary'));

  return (
    <div id={id} style={{ ...card, marginBottom: 14, fontSize: 13, lineHeight: 1.5 }}>
      <div style={{ color: MUTED }}>
        {from ? `These use your last full months, ${from === to ? monthLabel(from) : `${monthLabel(from)} to ${monthLabel(to)}`}. This month counts once it's over.`
          : 'These use your full months. There are none yet: this month counts once it\'s over.'}
      </div>

      <Part title="Savings rate">
        The part of your salary you didn't spend. Rent and other commitments count as spent; money you invested counts as kept.
        {s?.profileComplete ? (
          <>
            <Sum>({salary} salary − {fmtINR(Number(s.avgMonthlyExpense))} spent) ÷ {salary} = {salaryHidden ? '•••' : pct(s.actualSavingsRatePct)}</Sum>
            <div style={{ color: MUTED }}>
              {s.windowMonths ? `Both are the average of the last ${s.windowMonths === 1 ? 'full month' : `${s.windowMonths} full months`} with a salary.`
                : 'No full month has a salary yet, so this is your income now against an average month\'s spending.'}
              {' '}Your target is the one on Plan.{s.benchmarkRatePct != null && ' The guideline is a rule of thumb for your age.'}
            </div>
          </>
        ) : <div style={{ color: MUTED }}>It needs your salary, set on Plan.</div>}
      </Part>

      <Part title="Emergency fund">
        How long your savings would pay for your essential spending.
        {s?.emergencyFundMonths != null ? (
          <>
            <Sum>{profile?.liquidSavings != null && `${fmtINR(Number(profile.liquidSavings))} `}liquid savings ÷ {essentialAvg} a month = {Number(s.emergencyFundMonths).toFixed(1)} months</Sum>
            <div style={{ color: MUTED }}>Liquid savings is the amount in your profile on Plan. {essentialAvg} is your average essential spending in a month.</div>
          </>
        ) : <div style={{ color: MUTED }}>It needs your salary and your liquid savings, both set on Plan.</div>}
      </Part>

      <Part title="Essential vs discretionary">
        Everything you spent in those months, in two parts. Money you invested isn't in either.
        {essPct != null && (
          <>
            <div style={{ marginTop: 4 }}><strong>Essential, {essPct}%:</strong> {list('essential') || 'nothing'}</div>
            <div style={{ marginTop: 4 }}><strong>Discretionary, {100 - essPct}%:</strong> {list('discretionary') || 'nothing'}</div>
            {inBoth && <div style={{ color: MUTED, marginTop: 4 }}>A category in both is divided by its subcategories.</div>}
          </>
        )}
      </Part>
    </div>
  );
}
