import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { markDone } from '../api/checkIn.js';
import AffordCheck from './AffordCheck.jsx';
import CheckIn from './CheckIn.jsx';
import FreshnessBanner from './FreshnessBanner.jsx';
import NeedsAttention from './NeedsAttention.jsx';
import SafeToSpend from './SafeToSpend.jsx';
import TransactionDrawer from './TransactionDrawer.jsx';
import WrapUp from './WrapUp.jsx';

/**
 * Home (Phase 13.2), the current month only: how much can I safely spend today, can I afford
 * this, and what needs my attention — on the first screen of a phone. Past months are in Insights.
 * Above them, until it's done, last month's wrap-up or the week's check-in (13.4 part D), never both:
 * the server picks. `readOnly` (the demo) shows it without Done.
 */
export default function Home({ refreshKey = 0, mobile = false, readOnly = false, onAdd, onNothingSince, onGo }) {
  // No month in the asks: the server's clock decides what "this month" is (UTC on the demo, so
  // the browser can be a month ahead of it just after midnight on the 1st).
  const bva = useApi('/api/summary/budget-vs-actual', refreshKey);
  const salary = useApi('/api/salary/month', refreshKey);
  const month = bva.data?.month ?? salary.data?.month;
  const insights = useApi('/api/advisor/insights', refreshKey);
  const [drilldown, setDrilldown] = useState(null);

  const [doneCount, setDoneCount] = useState(0);
  const [doneKey, setDoneKey] = useState(null);         // hides a done card at once, before the next answer
  const card = useApi('/api/check-in', refreshKey + doneCount);
  const { week, wrapUp } = card.data ?? {};
  const [kind, start] = wrapUp ? ['month', `${wrapUp.month}-01`] : week ? ['week', week.start] : [];
  const key = kind && `${kind} ${start}`;
  const shown = key && key !== doneKey ? (wrapUp ?? week) : null;
  // The card and the banner both ask what's missing: only one of them at a time, so the banner waits
  // until it's known whether there is a card, or another after the one just done.
  const waiting = !card.error && (!card.data || key === doneKey);
  const cardAsks = shown ? !shown.everythingIn || bva.loading : waiting;   // loading: just after "Nothing since"

  async function done() {
    await markDone(kind, start);
    setDoneKey(key);
    setDoneCount((n) => n + 1);
  }
  const cardProps = {
    backupDaysAgo: readOnly ? null : card.data?.backupDaysAgo, onAdd, onNothingSince, onDone: readOnly ? undefined : done,
  };

  return (
    <>
      {shown && wrapUp && <WrapUp key={key} data={wrapUp} folded={mobile} {...cardProps} onOpenPlan={() => onGo('plan')} />}
      {shown && !wrapUp && <CheckIn key={key} week={week} {...cardProps} />}
      {month && !cardAsks && <FreshnessBanner month={month} data={bva.data} onAdd={onAdd} onNothingSince={onNothingSince} compact />}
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
      {drilldown && month && (
        <TransactionDrawer month={month} category={drilldown} txnType="expense" onClose={() => setDrilldown(null)} />
      )}
    </>
  );
}
