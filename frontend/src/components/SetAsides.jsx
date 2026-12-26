import { useEffect, useState } from 'react';
import { changeSetAside, closeSetAside, createSetAside, getSetAsides } from '../api/setAsides.js';
import { fmtINR, monthLabel } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.15 25)';
const GREEN = 'oklch(0.55 0.12 150)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };
const quiet = { padding: '6px 12px', borderRadius: 8, fontSize: 13, fontWeight: 600, cursor: 'pointer',
                border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)' };
const primary = { padding: '7px 14px', borderRadius: 8, fontSize: 13, fontWeight: 600, cursor: 'pointer',
                  border: 'none', background: GREEN, color: '#fff' };

const whole = (n) => fmtINR(Math.round(Number(n)));
const asInput = (n) => (n == null ? '' : String(Number(n)));
const EMPTY = { name: '', monthlyAmount: '', target: '' };

/**
 * Set-asides (Phase 13.3) on Plan: money put aside each month for a big purchase or a yearly
 * bill. Each shows its monthly amount, its balance (worked out by the server: every month's
 * amount since it started, less what was paid from it) and progress towards its target. The
 * owner can add one, change one (an amount change applies from this month) or close one;
 * closing stops the monthly amount, and it stays listed until its balance is spent. The
 * suggestion line is the server's: how much the big months ran over a typical month.
 */
export default function SetAsides({ readOnly = false, onSaved }) {
  const [data, setData] = useState(null);
  const [editing, setEditing] = useState(null);   // 'new' | an id
  const [draft, setDraft] = useState(EMPTY);
  const [closing, setClosing] = useState(null);   // id awaiting "Close it"
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [msg, setMsg] = useState(null);

  useEffect(() => {
    getSetAsides().then(setData).catch((e) => setError(e.message));
  }, []);

  if (!data) {
    return <div style={{ ...card, color: error ? RED : MUTED }}>{error || 'Loading set-asides…'}</div>;
  }

  async function write(call, done) {
    setBusy(true); setError(null); setMsg(null);
    try {
      setData(await call());
      setEditing(null); setClosing(null); setDraft(EMPTY);
      setMsg(done);
      onSaved?.();
      setTimeout(() => setMsg(null), 3000);
    } catch (err) {
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to change set-asides.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  const amountOk = Number(draft.monthlyAmount) > 0;
  const targetOk = draft.target === '' || Number(draft.target) > 0;
  const draftOk = draft.name.trim() !== '' && amountOk && targetOk;
  const body = () => ({ name: draft.name.trim(), monthlyAmount: Number(draft.monthlyAmount),
                        target: draft.target === '' ? null : Number(draft.target) });

  function startEdit(item) {
    setEditing(item.id); setClosing(null); setError(null);
    setDraft({ name: item.name, monthlyAmount: asInput(item.monthlyAmount), target: asInput(item.target) });
  }
  function startNew() {
    setEditing('new'); setClosing(null); setError(null); setDraft(EMPTY);
  }
  function submit(e) {
    e.preventDefault();
    if (busy || !draftOk) return;
    if (editing === 'new') write(() => createSetAside(body()), `Added ${draft.name.trim()}.`);
    else write(() => changeSetAside(editing, body()), `Saved — applies from ${monthLabel(data.month)}.`);
  }

  const form = (
    <form onSubmit={submit} aria-label={editing === 'new' ? 'New set-aside' : 'Change set-aside'}
          style={{ display: 'grid', gap: 10, padding: '12px 0', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))',
                   alignItems: 'end' }}>
      <label style={{ fontSize: 12.5, color: MUTED }}>Name
        <input value={draft.name} maxLength={60} placeholder="e.g. Phone"
               onChange={(e) => setDraft({ ...draft, name: e.target.value })} style={{ ...field, marginTop: 4 }} />
      </label>
      <label style={{ fontSize: 12.5, color: MUTED }}>Each month
        <input type="number" min="1" step="any" inputMode="decimal" value={draft.monthlyAmount}
               onChange={(e) => setDraft({ ...draft, monthlyAmount: e.target.value })}
               style={{ ...field, marginTop: 4, border: draft.monthlyAmount !== '' && !amountOk ? `1px solid ${RED}` : field.border }} />
      </label>
      <label style={{ fontSize: 12.5, color: MUTED }}>Target (optional)
        <input type="number" min="1" step="any" inputMode="decimal" value={draft.target}
               onChange={(e) => setDraft({ ...draft, target: e.target.value })}
               style={{ ...field, marginTop: 4, border: !targetOk ? `1px solid ${RED}` : field.border }} />
      </label>
      <div style={{ display: 'flex', gap: 8 }}>
        <button type="submit" disabled={busy || !draftOk}
                style={{ ...primary, opacity: busy || !draftOk ? 0.5 : 1, cursor: busy || !draftOk ? 'default' : 'pointer' }}>
          {busy ? 'Saving…' : editing === 'new' ? 'Add' : 'Save'}
        </button>
        <button type="button" onClick={() => { setEditing(null); setDraft(EMPTY); }} style={quiet}>Cancel</button>
      </div>
    </form>
  );

  const s = data.suggestion;
  return (
    <section style={card} aria-label="Set-asides">
      <h2 style={{ margin: '0 0 4px', fontSize: 18, fontWeight: 700 }}>Set-asides</h2>
      <div style={{ fontSize: 13, color: MUTED, marginBottom: 12 }}>
        Money put aside each month for a big purchase or a yearly bill, so the month you spend it doesn't
        overshoot. The app keeps count; moving the money to a separate account is up to you.
      </div>
      {s && Number(s.monthly) > 0 && (
        <div style={{ fontSize: 13.5, marginBottom: 12 }}>
          Your big months added about <strong>{whole(s.monthly)} a month</strong> over{' '}
          {s.months >= 12 ? 'the last year' : `the last ${s.months} months`}.
          {Number(data.monthlyTotal) > 0 && <span style={{ color: MUTED }}> You set aside {whole(data.monthlyTotal)} a month now.</span>}
        </div>
      )}

      {data.items.length === 0 && editing !== 'new' && (
        <div style={{ fontSize: 13.5, color: MUTED, padding: '6px 0 10px' }}>No set-asides yet.</div>
      )}
      {data.items.map((item) => {
        const target = item.target == null ? null : Number(item.target);
        const progress = target ? Math.max(0, Math.min(1, Number(item.balance) / target)) : null;
        const open = item.closedFrom == null;
        return (
          <div key={item.id} style={{ borderTop: '1px solid oklch(0.95 0.004 260)', padding: '12px 0' }}>
            {editing === item.id ? form : (
              <>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 12, flexWrap: 'wrap' }}>
                  <div style={{ fontSize: 15, fontWeight: 600 }}>{item.name}</div>
                  <div style={{ fontSize: 15, fontWeight: 600 }}>{whole(item.balance)} <span style={{ fontSize: 12.5, fontWeight: 500, color: MUTED }}>to use</span></div>
                </div>
                <div style={{ fontSize: 12.5, color: MUTED, marginTop: 2 }}>
                  {open
                    ? <>{whole(item.monthlyAmount)} a month since {monthLabel(item.since)}</>
                    : <>Closed from {monthLabel(item.closedFrom)} — listed until it's spent</>}
                  {Number(item.paid) > 0 && <> · {whole(item.paid)} paid from it</>}
                </div>
                {progress != null && (
                  <div style={{ marginTop: 8 }}>
                    <div style={{ height: 6, borderRadius: 99, background: 'oklch(0.95 0.005 260)', overflow: 'hidden' }}>
                      <div style={{ width: `${progress * 100}%`, height: '100%', background: GREEN }} />
                    </div>
                    <div style={{ fontSize: 12.5, color: MUTED, marginTop: 4 }}>{whole(item.balance)} of {whole(target)}</div>
                  </div>
                )}
                {!readOnly && open && (closing === item.id ? (
                  <div role="alertdialog" aria-label={`Close ${item.name}`}
                       style={{ marginTop: 10, fontSize: 13, display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
                    <span>Stop setting money aside for {item.name} from {monthLabel(data.month)}? What's in it stays until it's spent.</span>
                    <button type="button" disabled={busy} onClick={() => write(() => closeSetAside(item.id), `Closed ${item.name}.`)}
                            style={{ ...quiet, color: RED }}>Close it</button>
                    <button type="button" onClick={() => setClosing(null)} style={quiet}>Keep it</button>
                  </div>
                ) : (
                  <div style={{ marginTop: 10, display: 'flex', gap: 8 }}>
                    <button type="button" onClick={() => startEdit(item)} style={quiet} aria-label={`Change ${item.name}`}>Change</button>
                    <button type="button" onClick={() => { setClosing(item.id); setEditing(null); }} style={quiet}
                            aria-label={`Close ${item.name}`}>Close</button>
                  </div>
                ))}
              </>
            )}
          </div>
        );
      })}

      {editing === 'new' && <div style={{ borderTop: '1px solid oklch(0.95 0.004 260)' }}>{form}</div>}

      <div style={{ marginTop: 10, display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap' }}>
        {!readOnly && editing !== 'new' && (
          <button type="button" onClick={startNew} style={quiet}>Add a set-aside</button>
        )}
        {readOnly && <span style={{ fontSize: 13, color: MUTED }}>Demo is read-only.</span>}
        {msg && <span style={{ fontSize: 13, fontWeight: 600, color: 'oklch(0.5 0.12 150)' }}>{msg}</span>}
        {error && <span role="alert" style={{ fontSize: 13, color: RED }}>{error}</span>}
      </div>
    </section>
  );
}
