import { useState, useEffect } from 'react';
import { useApi } from './api/useApi.js';
import { fetchMe, logout } from './api/auth.js';
import { defaultMonth, fmtINR } from './lib/format.js';
import { useIsMobile } from './lib/useIsMobile.js';
import Login from './components/Login.jsx';
import MonthPicker from './components/MonthPicker.jsx';
import BudgetVsActual from './components/BudgetVsActual.jsx';
import CategoryBreakdown from './components/CategoryBreakdown.jsx';
import SpendTrend from './components/SpendTrend.jsx';
import TransactionDrawer from './components/TransactionDrawer.jsx';
import ReviewQueue from './components/ReviewQueue.jsx';
import AddTransaction from './components/AddTransaction.jsx';
import AskQuery from './components/AskQuery.jsx';
import Advisor from './components/Advisor.jsx';
import Budgets from './components/Budgets.jsx';
import Transactions from './components/Transactions.jsx';
import SalaryCard from './components/SalaryCard.jsx';
import FreshnessBanner from './components/FreshnessBanner.jsx';
import SalarySettings from './components/SalarySettings.jsx';
import { PrivacyProvider, usePrivacy } from './lib/privacy.jsx';
import CategoryAverages from './components/CategoryAverages.jsx';
import SplitReview from './components/SplitReview.jsx';

const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const cardLabel = { fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' };
const cardValue = { fontSize: 24, fontWeight: 700, marginTop: 6, letterSpacing: '-0.01em' };

/** Summary strip — every figure maps straight from endpoint JSON (no client aggregation). */
function SummaryStrip({ byCategory, budgetVsActual, mobile }) {
  const spent = byCategory?.totalSpent;
  const investment = budgetVsActual?.items.find((i) => i.goalType === 'target');
  const caps = budgetVsActual?.items.filter((i) => i.goalType === 'cap') ?? [];
  const overCount = caps.filter((i) => i.status === 'OVER').length;

  return (
    <div style={{ display: 'grid', gridTemplateColumns: mobile ? '1fr' : 'repeat(3,1fr)', gap: 14, marginBottom: 20 }}>
      <div style={card}>
        <div style={cardLabel}>Spent this month</div>
        <div style={cardValue}>{spent != null ? fmtINR(spent) : '—'}</div>
      </div>
      <div style={card}>
        <div style={cardLabel}>Invested this month</div>
        <div style={{ ...cardValue, color: 'oklch(0.5 0.13 255)' }}>{investment ? fmtINR(investment.actual) : '—'}</div>
      </div>
      <div style={card}>
        <div style={cardLabel}>Categories over budget</div>
        <div style={cardValue}>{caps.length ? `${overCount} of ${caps.length}` : '—'}</div>
      </div>
    </div>
  );
}

const navBtn = (active) => ({
  padding: '7px 14px', borderRadius: 9, fontSize: 13.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid ' + (active ? 'transparent' : 'oklch(0.88 0.006 260)'),
  background: active ? 'oklch(0.28 0.02 260)' : '#fff',
  color: active ? '#fff' : 'oklch(0.35 0.015 260)',
});

export default function App() {
  // Session identity (Phase 6). The mount-time fetchMe doubles as the CSRF-cookie
  // bootstrap; with security disabled the backend reports a synthetic owner, so the
  // login screen only ever appears under the `secure` profile. authVersion remounts
  // the app body after login/logout so every useApi re-fetches with the new session.
  const [auth, setAuth] = useState({ loading: true, authenticated: false });
  const [authVersion, setAuthVersion] = useState(0);
  useEffect(() => {
    fetchMe()
      .then((me) => setAuth({ loading: false, ...me }))
      .catch(() => setAuth({ loading: false, authenticated: false }));
  }, [authVersion]);

  if (auth.loading) return null;
  if (!auth.authenticated) {
    return <Login demoLogin={auth.demoLogin}
                  onLogin={(me) => { setAuth({ loading: false, ...me }); setAuthVersion((v) => v + 1); }} />;
  }
  return (
    <PrivacyProvider>
      <Dashboard key={authVersion} auth={auth}
                 onLogout={() => logout().finally(() => setAuthVersion((v) => v + 1))} />
    </PrivacyProvider>
  );
}

function Dashboard({ auth, onLogout }) {
  const readOnly = auth.role === 'DEMO';
  const isMobile = useIsMobile();
  const { salaryHidden, toggleSalary } = usePrivacy();
  // Bumped after an in-app create so every read-only view re-fetches (no page reload).
  const [dataVersion, setDataVersion] = useState(0);
  const { data: months } = useApi('/api/months', dataVersion);
  const [month, setMonth] = useState(null);
  // 'overview' (dashboard) | 'add' (Phase 3 entry form) | 'ask' (Phase 4 NL query) | 'advisor' |
  // 'review' (queue) | 'budgets' (salary + budgets, Phases 10/12) | 'transactions' (Phase 11 ledger).
  const [view, setView] = useState('overview');
  // Drill-down target: { category, txnType } or null. txnType selects which flow
  // the drawer shows — 'expense' for spend rows, 'investment' for the Investment row.
  const [drilldown, setDrilldown] = useState(null);

  // Open on the current month once the list arrives (the server always lists it).
  useEffect(() => {
    if (months && months.length && !month) setMonth(defaultMonth(months));
  }, [months, month]);

  // Close the drill-down when the month changes (its rows would be stale).
  useEffect(() => { setDrilldown(null); }, [month]);

  const bva = useApi(month ? `/api/summary/budget-vs-actual?month=${month}` : null, dataVersion);
  const byCat = useApi(month ? `/api/summary/by-category?month=${month}` : null, dataVersion);
  const trend = useApi(months && months.length
    ? `/api/summary/trend?from=${months[0]}&to=${months[months.length - 1]}`
    : null, dataVersion);
  // Phase 3.2 averages — all-time, no month param; refreshes with dataVersion like the rest.
  const averages = useApi('/api/summary/category-averages', dataVersion);

  return (
    <div style={{ fontFamily: "'Public Sans',system-ui,sans-serif", color: 'oklch(0.24 0.01 260)', background: 'oklch(0.985 0.003 255)', minHeight: '100vh', padding: '32px clamp(14px, 4vw, 28px) 56px', fontFeatureSettings: "'tnum' 1", WebkitFontSmoothing: 'antialiased' }}>
      <style>{'@keyframes shimmer{0%{background-position:-460px 0;}100%{background-position:460px 0;}}'}</style>
      <div style={{ maxWidth: 1180, margin: '0 auto' }}>

        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-end', gap: 24, flexWrap: 'wrap', marginBottom: 22 }}>
          <div>
            <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.14em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)', marginBottom: 6 }}>Personal Finance</div>
            <h1 style={{ margin: 0, fontSize: 26, fontWeight: 700, letterSpacing: '-0.01em' }}>
              {view === 'review' ? 'Review' : view === 'add' ? 'Add Transaction' : view === 'ask' ? 'Ask' : view === 'advisor' ? 'Advisor' : view === 'budgets' ? 'Salary & budgets' : view === 'transactions' ? 'Transactions' : 'Overview'}
            </h1>
            <div style={{ marginTop: 5, fontSize: 13, color: 'oklch(0.52 0.012 260)' }}>
              {view === 'review'
                ? 'Confirm or reject AI categorizations · edits touch merchant/subcategory only'
                : view === 'add'
                ? 'Log an expense · the category is suggested, always your final call'
                : view === 'ask'
                ? 'Ask about your spending · answers come only from your recorded data, never invented'
                : view === 'advisor'
                ? 'Should-I-buy checks, savings health, and what to improve · guidance, not financial advice'
                : view === 'budgets'
                ? 'Your monthly salary and a limit per category · they drive the bars, the salary card and the Advisor'
                : view === 'transactions'
                ? 'Every entry, newest first · multi-item entries listed item by item'
                : 'All figures in ₹ (INR) · read-only'}
            </div>
          </div>
          <div style={{ display: 'flex', gap: 14, alignItems: 'center', flexWrap: 'wrap' }}>
            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
              <button type="button" style={navBtn(view === 'overview')} onClick={() => setView('overview')}>Overview</button>
              <button type="button" style={navBtn(view === 'transactions')} onClick={() => setView('transactions')}>Transactions</button>
              <button type="button" style={navBtn(view === 'add')} onClick={() => setView('add')}>Add</button>
              <button type="button" style={navBtn(view === 'ask')} onClick={() => setView('ask')}>Ask</button>
              <button type="button" style={navBtn(view === 'advisor')} onClick={() => setView('advisor')}>Advisor</button>
              <button type="button" style={navBtn(view === 'review')} onClick={() => setView('review')}>Review</button>
              <button type="button" style={navBtn(view === 'budgets')} onClick={() => setView('budgets')}>Salary &amp; budgets</button>
            </div>
            {/* Phase 12: masks every salary-derived figure on every tab — a screen-privacy switch. */}
            <button type="button" aria-pressed={salaryHidden} onClick={toggleSalary}
                    title={salaryHidden ? 'Show salary figures' : 'Hide salary figures (for when someone can see your screen)'}
                    style={{ ...navBtn(false), padding: '7px 11px', color: salaryHidden ? 'oklch(0.45 0.1 85)' : undefined }}>
              {salaryHidden ? 'Show salary' : 'Hide salary'}
            </button>
            {view === 'overview' && months && month && (
              <MonthPicker months={months} value={month} onChange={setMonth} />
            )}
            {import.meta.env.VITE_DEMO_BADGE && (
              <span style={{ fontSize: 12, fontWeight: 600, padding: '4px 10px', borderRadius: 999,
                             background: 'oklch(0.96 0.02 255)', color: 'oklch(0.45 0.08 255)',
                             border: '1px solid oklch(0.9 0.03 255)' }}>
                demo data · synthetic
              </span>
            )}
            {auth.loginRequired && (
              <>
                <span title={`logged in as ${auth.username}`}
                      style={{ fontSize: 12, fontWeight: 600, padding: '4px 10px', borderRadius: 999,
                               background: readOnly ? 'oklch(0.95 0.03 85)' : 'oklch(0.95 0.01 260)',
                               color: readOnly ? 'oklch(0.45 0.1 85)' : 'oklch(0.45 0.012 260)',
                               border: '1px solid ' + (readOnly ? 'oklch(0.88 0.05 85)' : 'oklch(0.9 0.006 260)') }}>
                  {readOnly ? 'demo · read-only' : auth.username}
                </span>
                <button type="button" onClick={onLogout}
                        style={{ ...navBtn(false), padding: '7px 11px' }}>Log out</button>
              </>
            )}
          </div>
        </div>

        {view === 'add' && <AddTransaction onCreated={() => setDataVersion((v) => v + 1)} readOnly={readOnly} />}
        {view === 'ask' && <AskQuery />}
        {view === 'advisor' && <Advisor readOnly={readOnly} onSaved={() => setDataVersion((v) => v + 1)} />}
        {view === 'review' && <><ReviewQueue readOnly={readOnly} /><SplitReview readOnly={readOnly} /></>}
        {view === 'budgets' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
            <SalarySettings readOnly={readOnly} onSaved={() => setDataVersion((v) => v + 1)} />
            <Budgets readOnly={readOnly} onSaved={() => setDataVersion((v) => v + 1)} />
          </div>
        )}
        {view === 'transactions' && <Transactions refreshKey={dataVersion} />}

        {view === 'overview' && month && (
          <>
            <FreshnessBanner month={month} data={bva.data} onAdd={readOnly ? undefined : () => setView('add')} />
            <SalaryCard month={month} refreshKey={dataVersion} onSetSalary={() => setView('budgets')} />
            <SummaryStrip byCategory={byCat.data} budgetVsActual={bva.data} mobile={isMobile} />
            <BudgetVsActual month={month} data={bva.data} loading={bva.loading} error={bva.error}
                            onSelectRow={(category, goalType) => setDrilldown({
                              category, txnType: goalType === 'target' ? 'investment' : 'expense',
                            })} />
            {/* minWidth:0 on the cells: grid items default to min-width:auto, and the
                Recharts ResponsiveContainer would otherwise hold the track open. */}
            <div style={{ display: 'grid', gridTemplateColumns: isMobile ? '1fr' : 'minmax(360px,5fr) 7fr', gap: 20 }}>
              <div style={{ minWidth: 0 }}>
                <CategoryBreakdown month={month} data={byCat.data} loading={byCat.loading} error={byCat.error}
                                   onSelectCategory={(category) => setDrilldown({ category, txnType: 'expense' })} />
              </div>
              <div style={{ minWidth: 0 }}>
                <SpendTrend selectedMonth={month} data={trend.data} loading={trend.loading} error={trend.error} />
              </div>
            </div>
            <CategoryAverages data={averages.data} loading={averages.loading} error={averages.error} />
          </>
        )}
      </div>

      {view === 'overview' && month && drilldown && (
        <TransactionDrawer month={month} category={drilldown.category} txnType={drilldown.txnType}
                           onClose={() => setDrilldown(null)} />
      )}
    </div>
  );
}
