import Budgets from './Budgets.jsx';
import PlanSummary from './PlanSummary.jsx';
import ProfileCard from './ProfileCard.jsx';
import SalarySettings from './SalarySettings.jsx';
import SetAsides from './SetAsides.jsx';

/**
 * Plan (Phase 13.2): the settings that drive every figure. Phase 13.3 order: this month's plan
 * (salary − commitments − set-asides = flexible money), salary, monthly commitments, set-asides,
 * everyday budgets, then the profile the Advisor uses. A save anywhere refreshes the summary.
 */
export default function Plan({ readOnly = false, refreshKey = 0, onSaved }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <PlanSummary refreshKey={refreshKey} />
      <SalarySettings readOnly={readOnly} onSaved={onSaved} />
      <Budgets kind="commitments" readOnly={readOnly} onSaved={onSaved} />
      <SetAsides readOnly={readOnly} onSaved={onSaved} />
      <Budgets kind="everyday" readOnly={readOnly} onSaved={onSaved} />
      <ProfileCard readOnly={readOnly} onSaved={onSaved} refreshKey={refreshKey} />
    </div>
  );
}
