import { useState } from 'react';
import AffordCheck from './AffordCheck.jsx';
import FinancialHealth from './FinancialHealth.jsx';
import ProfileCard from './ProfileCard.jsx';
import WhatToWatch from './WhatToWatch.jsx';

/** The Advisor page, until 13.2's tabs give each part its own place (Home, Insights, Plan). */
export default function Advisor({ readOnly = false, onSaved }) {
  const [version, setVersion] = useState(0);   // bump to refetch health/insights after a profile save
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <FinancialHealth refreshKey={version} />
      <AffordCheck />
      <WhatToWatch refreshKey={version} />
      <ProfileCard readOnly={readOnly} onSaved={() => { setVersion((v) => v + 1); onSaved?.(); }} />
    </div>
  );
}
