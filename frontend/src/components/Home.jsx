import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { currentMonth } from '../lib/format.js';
import AffordCheck from './AffordCheck.jsx';
import FreshnessBanner from './FreshnessBanner.jsx';
import NeedsAttention from './NeedsAttention.jsx';
import SafeToSpend from './SafeToSpend.jsx';
import TransactionDrawer from './TransactionDrawer.jsx';

/**
 * Home (Phase 13.2), the current month only: how much can I safely spend today, can I afford
 * this, and what needs my attention — on the first screen of a phone. Past months are in Insights.
 */
export default function Home({ refreshKey = 0, mobile = false, onAdd, onGo }) {
  const month = currentMonth();
  const bva = useApi(`/api/summary/budget-vs-actual?month=${month}`, refreshKey);
  const salary = useApi(`/api/salary/month?month=${month}`, refreshKey);
  const insights = useApi('/api/advisor/insights', refreshKey);
  const [drilldown, setDrilldown] = useState(null);

  return (
    <>
      <FreshnessBanner month={month} data={bva.data} onAdd={onAdd} compact />
      <div style={{ display: 'grid', gridTemplateColumns: mobile ? 'minmax(0,1fr)' : 'minmax(0,1fr) minmax(0,1fr)', gap: 12, alignItems: 'start' }}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12, minWidth: 0 }}>
          <SafeToSpend data={salary.data} onSetSalary={() => onGo('plan')} />
          <AffordCheck />
        </div>
        <NeedsAttention insights={insights.data} onOpenCategory={setDrilldown} onSeeAll={() => onGo('insights')} />
      </div>
      <div style={{ marginTop: 18, textAlign: 'center' }}>
        <button type="button" onClick={() => onGo('insights')}
                style={{ padding: 0, border: 'none', background: 'none', cursor: 'pointer', fontSize: 14, fontWeight: 600, color: 'oklch(0.45 0.1 255)' }}>
          This month in detail →
        </button>
      </div>
      {drilldown && (
        <TransactionDrawer month={month} category={drilldown} txnType="expense" onClose={() => setDrilldown(null)} />
      )}
    </>
  );
}
