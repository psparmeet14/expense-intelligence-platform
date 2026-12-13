import Budgets from './Budgets.jsx';
import ProfileCard from './ProfileCard.jsx';
import SalarySettings from './SalarySettings.jsx';

/**
 * Plan (Phase 13.2): the settings that drive every figure — salary, a budget per category, and
 * the profile the Advisor uses. 13.3 adds commitments and set-asides here.
 */
export default function Plan({ readOnly = false, refreshKey = 0, onSaved }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <SalarySettings readOnly={readOnly} onSaved={onSaved} />
      <Budgets readOnly={readOnly} onSaved={onSaved} />
      <ProfileCard readOnly={readOnly} onSaved={onSaved} refreshKey={refreshKey} />
    </div>
  );
}
