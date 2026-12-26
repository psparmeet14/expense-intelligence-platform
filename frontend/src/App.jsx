import { useState, useEffect } from 'react';
import { useApi } from './api/useApi.js';
import { fetchMe, logout } from './api/auth.js';
import { defaultMonth } from './lib/format.js';
import { useIsMobile } from './lib/useIsMobile.js';
import { TABS, useTab } from './lib/useTab.js';
import { PrivacyProvider, usePrivacy } from './lib/privacy.jsx';
import Login from './components/Login.jsx';
import AccountMenu from './components/AccountMenu.jsx';
import AddSheet from './components/AddSheet.jsx';
import { DesktopTabs, EyeButton, TAB_BAR_HEIGHT, TabBar } from './components/Navigation.jsx';
import Home from './components/Home.jsx';
import Activity from './components/Activity.jsx';
import Plan from './components/Plan.jsx';
import Insights from './components/Insights.jsx';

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

/**
 * The signed-in app (Phase 13.2): four tabs — Home, Activity, Plan, Insights — kept in the
 * address; a bottom tab bar on a phone, header tabs on desktop; Add as a sheet from anywhere.
 */
function Dashboard({ auth, onLogout }) {
  const readOnly = auth.role === 'DEMO';
  const isMobile = useIsMobile();
  const { salaryHidden, toggleSalary } = usePrivacy();
  const [tab, setTab] = useTab();
  // Bumped after a save anywhere so every view re-fetches (no page reload).
  const [dataVersion, setDataVersion] = useState(0);
  const refresh = () => setDataVersion((v) => v + 1);
  const [adding, setAdding] = useState(false);
  const [note, setNote] = useState(null);   // "Added ₹X · Category", after the sheet closes

  const { data: months } = useApi('/api/months', dataVersion);
  const [month, setMonth] = useState(null);   // Insights' month, kept across tab switches
  useEffect(() => {
    if (months && months.length && !month) setMonth(defaultMonth(months));
  }, [months, month]);

  useEffect(() => {
    if (!note) return undefined;
    const t = setTimeout(() => setNote(null), 3000);
    return () => clearTimeout(t);
  }, [note]);

  const openAdd = readOnly ? undefined : () => setAdding(true);
  const title = TABS.find((t) => t.id === tab).label;

  return (
    <div style={{ fontFamily: "'Public Sans',system-ui,sans-serif", color: 'oklch(0.24 0.01 260)', background: 'oklch(0.985 0.003 255)', minHeight: '100vh',
                  padding: isMobile ? `16px 14px calc(${TAB_BAR_HEIGHT + 32}px + env(safe-area-inset-bottom))` : '24px clamp(14px, 4vw, 28px) 56px',
                  fontFeatureSettings: "'tnum' 1", WebkitFontSmoothing: 'antialiased' }}>
      <style>{'@keyframes shimmer{0%{background-position:-460px 0;}100%{background-position:460px 0;}}'}</style>
      <div style={{ maxWidth: 1180, margin: '0 auto' }}>

        <header style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: isMobile ? 14 : 22 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 22, minWidth: 0 }}>
            <h1 style={{ margin: 0, fontSize: isMobile ? 22 : 24, fontWeight: 700, letterSpacing: '-0.01em' }}>{title}</h1>
            {!isMobile && <DesktopTabs tab={tab} onChange={setTab} />}
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            {import.meta.env.VITE_DEMO_BADGE && (
              <span style={{ fontSize: 11.5, fontWeight: 600, padding: '4px 9px', borderRadius: 999, whiteSpace: 'nowrap',
                             background: 'oklch(0.96 0.02 255)', color: 'oklch(0.45 0.08 255)',
                             border: '1px solid oklch(0.9 0.03 255)' }}>
                demo data · synthetic
              </span>
            )}
            {!isMobile && openAdd && (
              <button type="button" onClick={openAdd}
                      style={{ padding: '8px 14px', borderRadius: 9, border: 'none', cursor: 'pointer', fontSize: 13.5, fontWeight: 600,
                               background: 'oklch(0.28 0.02 260)', color: '#fff' }}>
                + Add expense
              </button>
            )}
            <EyeButton hidden={salaryHidden} onToggle={toggleSalary} />
            {auth.loginRequired && <AccountMenu username={auth.username} readOnly={readOnly} onLogout={onLogout} />}
          </div>
        </header>

        {tab === 'home' && <Home refreshKey={dataVersion} mobile={isMobile} onAdd={openAdd} onGo={setTab} />}
        {tab === 'activity' && <Activity refreshKey={dataVersion} readOnly={readOnly} />}
        {tab === 'plan' && <Plan readOnly={readOnly} refreshKey={dataVersion} onSaved={refresh} />}
        {tab === 'insights' && (
          <Insights months={months} month={month} onMonth={setMonth} refreshKey={dataVersion} onSetSalary={() => setTab('plan')} />
        )}
      </div>

      {isMobile && <TabBar tab={tab} onChange={setTab} onAdd={openAdd} />}
      {adding && (
        <AddSheet mobile={isMobile} onClose={() => setAdding(false)}
                  onCreated={(text) => { setAdding(false); refresh(); setNote(text || 'Added.'); }} />
      )}
      {note && (
        <div role="status"
             style={{ position: 'fixed', left: '50%', transform: 'translateX(-50%)', zIndex: 70,
                      bottom: isMobile ? `calc(${TAB_BAR_HEIGHT + 30}px + env(safe-area-inset-bottom))` : 28,
                      background: 'oklch(0.28 0.02 260)', color: '#fff', fontSize: 13.5, fontWeight: 600,
                      padding: '10px 16px', borderRadius: 10, boxShadow: '0 6px 18px oklch(0.2 0.02 260 / 0.25)', whiteSpace: 'nowrap' }}>
          {note}
        </div>
      )}
    </div>
  );
}
