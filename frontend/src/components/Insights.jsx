import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { currentMonth } from '../lib/format.js';
import AskQuery from './AskQuery.jsx';
import BudgetVsActual from './BudgetVsActual.jsx';
import CategoryAverages from './CategoryAverages.jsx';
import CategoryBreakdown from './CategoryBreakdown.jsx';
import FinancialHealth from './FinancialHealth.jsx';
import MonthPicker from './MonthPicker.jsx';
import SalaryCard from './SalaryCard.jsx';
import SpendTrend from './SpendTrend.jsx';
import TransactionDrawer from './TransactionDrawer.jsx';
import WhatToWatch from './WhatToWatch.jsx';
import WrapUp from './WrapUp.jsx';

const gap = { marginBottom: 20 };

/**
 * Insights (Phase 13.2): the detail, for any month — Ask at the top, then the picked month's
 * salary, budgets, what to watch and where it went, then financial health, the trend and the averages. A past
 * month opens with its wrap-up (13.4 part D), the same one Home showed after it ended.
 */
export default function Insights({ months, month, onMonth, refreshKey = 0, onSetSalary }) {
  const [drilldown, setDrilldown] = useState(null);
  const bva = useApi(month ? `/api/summary/budget-vs-actual?month=${month}` : null, refreshKey);
  // On the 1st the server can still be in the month before (UTC on the demo): it says no then, and
  // the wrap-up just isn't there yet.
  const wrapUp = useApi(month && month < currentMonth() ? `/api/wrap-up?month=${month}` : null, refreshKey);
  const byCat = useApi(month ? `/api/summary/by-category?month=${month}` : null, refreshKey);
  const trend = useApi(months && months.length
    ? `/api/summary/trend?from=${months[0]}&to=${months[months.length - 1]}`
    : null, refreshKey);
  const averages = useApi('/api/summary/category-averages', refreshKey);

  function pick(m) {
    setDrilldown(null);   // its rows would be stale
    onMonth(m);
  }

  return (
    <>
      <div style={gap}><AskQuery /></div>

      {months && month && (
        <div style={{ ...gap, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700 }}>Month in detail</h2>
          <MonthPicker months={months} value={month} onChange={pick} />
        </div>
      )}

      {month && (
        <>
          {wrapUp.data?.month === month && <div style={gap}><WrapUp data={wrapUp.data} past /></div>}
          <SalaryCard month={month} refreshKey={refreshKey} onSetSalary={onSetSalary} />
          <BudgetVsActual month={month} data={bva.data} loading={bva.loading} error={bva.error}
                          onSelectRow={(category, goalType) => setDrilldown({
                            category, txnType: goalType === 'target' ? 'investment' : 'expense',
                          })} />
          <div style={gap}><WhatToWatch month={month} refreshKey={refreshKey} /></div>
          <div style={gap}>
            <CategoryBreakdown month={month} data={byCat.data} loading={byCat.loading} error={byCat.error}
                               onSelectCategory={(category) => setDrilldown({ category, txnType: 'expense' })} />
          </div>
        </>
      )}

      <div style={gap}><FinancialHealth refreshKey={refreshKey} /></div>
      <div style={gap}>
        <SpendTrend selectedMonth={month} data={trend.data} loading={trend.loading} error={trend.error} />
      </div>
      <CategoryAverages data={averages.data} loading={averages.loading} error={averages.error} />

      {month && drilldown && (
        <TransactionDrawer month={month} category={drilldown.category} txnType={drilldown.txnType}
                           onClose={() => setDrilldown(null)} />
      )}
    </>
  );
}
