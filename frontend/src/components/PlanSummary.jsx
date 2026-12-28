import { useEffect, useState } from 'react';
import { getPlan } from '../api/plan.js';
import { fmtINR } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import { AMBER, MUTED, card } from '../lib/ui.js';


const whole = (n) => fmtINR(Math.round(Number(n)));
const pct = (n) => `${Number(n).toFixed(Number(n) % 1 === 0 ? 0 : 1)}%`;

/**
 * This month's plan (Phase 13.3), at the top of Plan: salary − commitments − set-asides =
 * flexible money; what the plan keeps (investment + set-asides) against the savings target; and
 * a warning when the everyday budgets add up to more than the flexible money. The server works
 * out every figure. Hiding salary masks the salary-derived ones: salary, flexible money, the
 * per-day figure, the share kept and the gap over the flexible money.
 */
export default function PlanSummary({ refreshKey = 0 }) {
  const { salaryHidden } = usePrivacy();
  const [plan, setPlan] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    getPlan().then(setPlan).catch((e) => setError(e.message));
  }, [refreshKey]);

  if (!plan) {
    return <div style={{ ...card, color: error ? 'var(--over)' : MUTED }}>{error || 'Loading your plan…'}</div>;
  }

  const money = (n) => (salaryHidden ? MASK : whole(n));
  const heading = <h2 style={{ margin: '0 0 8px', fontSize: 18, fontWeight: 700 }}>This month's plan</h2>;

  if (plan.salary == null || !plan.commitmentsSet) {
    return (
      <section style={card} aria-label="This month's plan">
        {heading}
        <div style={{ fontSize: 14, color: MUTED }}>
          {plan.salary == null
            ? 'Set your salary below to see how much is yours to spend each month.'
            : 'Set your monthly commitments below (rent, home, investment, utilities and bills) to see your flexible money.'}
        </div>
      </section>
    );
  }

  const target = plan.savingsTargetPct == null ? null : Number(plan.savingsTargetPct);
  const belowTarget = !salaryHidden && target != null && Number(plan.keepsPct) < target;

  return (
    <section style={card} aria-label="This month's plan">
      {heading}
      <div style={{ fontSize: 16, lineHeight: 1.6 }}>
        Salary {money(plan.salary)} − commitments {whole(plan.commitments)} − set-asides {whole(plan.setAsides)} ={' '}
        <strong>{money(plan.flexible)} flexible</strong>{' '}
        <span style={{ color: MUTED }}>(about {money(plan.flexiblePerDay)} a day)</span>
      </div>
      <div style={{ fontSize: 14, color: MUTED, marginTop: 8 }}>
        Your plan keeps at least {whole(plan.keeps)} (investment + set-asides)
        {salaryHidden ? '.' : <>, {pct(plan.keepsPct)} of your salary.</>}
        {target != null && !salaryHidden && (belowTarget
          ? <span style={{ color: AMBER, fontWeight: 600 }}> That's under your {pct(target)} target.</span>
          : <> Your target is {pct(target)}.</>)}
      </div>
      {plan.everydayOver != null && (
        <div role="status" style={{ fontSize: 14, color: AMBER, fontWeight: 600, marginTop: 8 }}>
          Your everyday budgets add up to {whole(plan.everydayBudgets)}
          {salaryHidden ? ', more than your flexible money.' : <>, {whole(plan.everydayOver)} more than your flexible money.</>}
        </div>
      )}
    </section>
  );
}
