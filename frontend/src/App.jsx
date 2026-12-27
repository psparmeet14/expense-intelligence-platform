import { useState, useEffect } from 'react';
import { useApi } from './api/useApi.js';
import { deleteEntry, markCaughtUp } from './api/entry.js';
import { defaultMonth } from './lib/format.js';
import { canAddAlone, refreshKept } from './lib/kept.js';
import { removeWaiting, useWaiting, waiting as waitingNow } from './lib/outbox.js';
import { useIsMobile } from './lib/useIsMobile.js';
import { useSession } from './lib/useSession.js';
import { TABS, useTab } from './lib/useTab.js';
import { PrivacyProvider, usePrivacy } from './lib/privacy.jsx';
import Login from './components/Login.jsx';
import AccountMenu from './components/AccountMenu.jsx';
import AddSheet from './components/AddSheet.jsx';
import Held from './components/Held.jsx';
import Sheet from './components/Sheet.jsx';
import { CantReach, WaitingButton, WaitingList, placeName } from './components/Waiting.jsx';
import { DesktopTabs, EyeButton, TAB_BAR_HEIGHT, TabBar } from './components/Navigation.jsx';
import Home from './components/Home.jsx';
import Activity from './components/Activity.jsx';
import Plan from './components/Plan.jsx';
import Insights from './components/Insights.jsx';

export default function App() {
  // Session identity (Phase 6): with security disabled the backend reports a synthetic owner, so the
  // login screen only ever appears where there is a sign-in. `version` remounts the app body after
  // login/logout so every useApi re-fetches with the new session.
  const session = useSession();
  const { auth, reach } = session;
  const [adding, setAdding] = useState(false);
  // Without the Mac (home build): known to be out of reach, or slow to say who this is. Or it turned out
  // to want a sign-in while an expense was being typed: that's finished first, and kept until then.
  const alone = reach === 'down' || (reach === 'slow' && auth.loading) || (adding && !auth.authenticated);

  return (
    <>
      {!auth.loading && !auth.authenticated && (
        <Held away={alone}><Login demoLogin={auth.demoLogin} onLogin={session.signedIn} /></Held>
      )}
      {(alone || (!auth.loading && auth.authenticated)) && (
        <PrivacyProvider>
          <Dashboard key={session.version} auth={auth} session={session} alone={alone} adding={adding} setAdding={setAdding} />
        </PrivacyProvider>
      )}
    </>
  );
}

/**
 * The signed-in app (Phase 13.2): four tabs — Home, Activity, Plan, Insights — kept in the
 * address; a bottom tab bar on a phone, header tabs on desktop; Add as a sheet from anywhere.
 * Phase 13.4 part B: `alone`, without the Mac, there are no figures, only adding and what's waiting.
 * The add sheet stays open across the two, and a page with something half typed comes back as it was.
 */
function Dashboard({ auth, session, alone, adding, setAdding }) {
  const readOnly = auth.role === 'DEMO';
  const isMobile = useIsMobile();
  const { salaryHidden, toggleSalary } = usePrivacy();
  const [tab, setTab] = useTab();
  // Bumped after a save anywhere so every view re-fetches (no page reload).
  const [dataVersion, setDataVersion] = useState(0);
  const refresh = () => setDataVersion((v) => v + 1);
  // What was just done: { text }, plus `added` ({ id, version, what }) while it can be undone.
  const [note, setNote] = useState(null);

  const waiting = useWaiting();
  const [listing, setListing] = useState(false);   // the sheet with what's waiting
  const { returns, arrived } = session;
  useEffect(() => { if (returns > 0) refresh(); }, [returns]);
  useEffect(() => {
    if (!arrived) return;
    refresh();
    setNote({ text: `${arrived.count} waiting ${arrived.count === 1 ? 'entry' : 'entries'} added` });
  }, [arrived]);
  useEffect(() => { if (!alone && !readOnly) refreshKept(); }, [alone, readOnly, dataVersion]);

  const { data: months } = useApi(alone ? null : '/api/months', dataVersion);
  const [month, setMonth] = useState(null);   // Insights' month, kept across tab switches
  useEffect(() => {
    if (months && months.length && !month) setMonth(defaultMonth(months));
  }, [months, month]);

  useEffect(() => {
    if (!note) return undefined;
    const t = setTimeout(() => setNote(null), note.added ? 8000 : 3000);
    return () => clearTimeout(t);
  }, [note]);

  function created(added, another) {
    if (!another) setAdding(false);
    if (added.waiting) {
      setNote({ text: `Saved on ${placeName(isMobile)} · ${waitingNow().length} waiting` });
      session.back();        // is the Mac really out of reach? If not, this sends it
      return;
    }
    refresh();
    setNote({ text: `Added ${added.what}`, added });
  }

  async function undo({ id, version, what }) {
    setNote({ text: 'Undoing…' });
    try {
      await deleteEntry(id, version);
      setNote({ text: `Removed ${what}` });
      refresh();
    } catch (err) {
      setNote({ text: `Couldn't undo it. ${err.message}` });
    }
  }

  async function nothingSince() {
    await markCaughtUp();
    refresh();
    setNote({ text: 'Logged up to today' });
  }

  function dropWaiting(id) {
    removeWaiting(id);
    session.back();          // it may have reached the Mac after all
  }

  const openAdd = readOnly || (alone && !canAddAlone()) ? undefined : () => setAdding(true);
  const title = alone ? 'Expenses' : TABS.find((t) => t.id === tab).label;

  return (
    <div style={{ fontFamily: "'Public Sans',system-ui,sans-serif", color: 'oklch(0.24 0.01 260)', background: 'oklch(0.985 0.003 255)', minHeight: '100vh',
                  padding: isMobile ? `16px 14px calc(${TAB_BAR_HEIGHT + 32}px + env(safe-area-inset-bottom))` : '24px clamp(14px, 4vw, 28px) 56px',
                  fontFeatureSettings: "'tnum' 1", WebkitFontSmoothing: 'antialiased' }}>
      <style>{'@keyframes shimmer{0%{background-position:-460px 0;}100%{background-position:460px 0;}}'}</style>
      <div style={{ maxWidth: 1180, margin: '0 auto' }}>

        <header style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: isMobile ? 14 : 22 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 22, minWidth: 0 }}>
            <h1 style={{ margin: 0, fontSize: isMobile ? 22 : 24, fontWeight: 700, letterSpacing: '-0.01em' }}>{title}</h1>
            {!isMobile && !alone && <DesktopTabs tab={tab} onChange={setTab} />}
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            {import.meta.env.VITE_DEMO_BADGE && (
              <span style={{ fontSize: 11.5, fontWeight: 600, padding: '4px 9px', borderRadius: 999, whiteSpace: 'nowrap',
                             background: 'oklch(0.96 0.02 255)', color: 'oklch(0.45 0.08 255)',
                             border: '1px solid oklch(0.9 0.03 255)' }}>
                demo data · synthetic
              </span>
            )}
            {!alone && <WaitingButton count={waiting.length} onOpen={() => setListing(true)} />}
            {!isMobile && !alone && openAdd && (
              <button type="button" onClick={openAdd}
                      style={{ padding: '8px 14px', borderRadius: 9, border: 'none', cursor: 'pointer', fontSize: 13.5, fontWeight: 600,
                               background: 'oklch(0.28 0.02 260)', color: '#fff' }}>
                + Add expense
              </button>
            )}
            {!alone && <EyeButton hidden={salaryHidden} onToggle={toggleSalary} />}
            {!alone && auth.loginRequired && <AccountMenu username={auth.username} readOnly={readOnly} onLogout={session.signOut} />}
          </div>
        </header>

        {alone && session.reach !== 'ok' && (
          <CantReach trying={session.reach === 'slow'} canAdd={!!openAdd} mobile={isMobile} items={waiting}
                     onAdd={openAdd} onRemove={dropWaiting} onRetry={() => session.back(1)} />
        )}
        <Held away={alone}>
          {tab === 'home' && (
            <Home refreshKey={dataVersion} mobile={isMobile} readOnly={readOnly} onAdd={openAdd} onNothingSince={readOnly ? undefined : nothingSince} onGo={setTab} />
          )}
          {tab === 'activity' && (
            <Activity refreshKey={dataVersion} readOnly={readOnly}
                      onChanged={(text) => { refresh(); if (text) setNote({ text }); }} />
          )}
          {tab === 'plan' && <Plan readOnly={readOnly} refreshKey={dataVersion} onSaved={refresh} />}
          {tab === 'insights' && (
            <Insights months={months} month={month} onMonth={setMonth} refreshKey={dataVersion} onSetSalary={() => setTab('plan')} />
          )}
        </Held>
      </div>

      {isMobile && !alone && <TabBar tab={tab} onChange={setTab} onAdd={openAdd} />}
      {adding && (
        <AddSheet mobile={isMobile} alone={alone} onClose={() => setAdding(false)} onCreated={created}
                  note={note && <Note note={note} onUndo={undo} />} />
      )}
      {listing && !alone && (
        <Sheet title={`Waiting on ${placeName(isMobile)}`} mobile={isMobile} onClose={() => setListing(false)}>
          <WaitingList items={waiting} onRemove={dropWaiting} />
        </Sheet>
      )}
      {note && !adding && (
        <div style={{ position: 'fixed', left: 0, right: 0, zIndex: 55, display: 'flex', justifyContent: 'center', pointerEvents: 'none',
                      bottom: isMobile ? `calc(${TAB_BAR_HEIGHT + 30}px + env(safe-area-inset-bottom))` : 28, padding: '0 14px' }}>
          <Note note={note} onUndo={undo} />
        </div>
      )}
    </div>
  );
}

/** "Added ₹37 · Eat Out/Order", with Undo while it can be undone (Phase 13.4). */
function Note({ note, onUndo }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 14, width: 'fit-content', maxWidth: '100%', boxSizing: 'border-box',
                  background: 'oklch(0.28 0.02 260)', color: '#fff', fontSize: 13.5, fontWeight: 600, pointerEvents: 'auto',
                  padding: '10px 16px', borderRadius: 10, boxShadow: '0 6px 18px oklch(0.2 0.02 260 / 0.25)' }}>
      <span role="status">{note.text}</span>
      {note.added && (
        <button type="button" onClick={() => onUndo(note.added)}
                style={{ padding: '6px 8px', margin: '-6px -8px', border: 'none', background: 'none', cursor: 'pointer', fontFamily: 'inherit',
                         fontSize: 13.5, fontWeight: 700, color: 'oklch(0.85 0.1 150)' }}>Undo</button>
      )}
    </div>
  );
}
