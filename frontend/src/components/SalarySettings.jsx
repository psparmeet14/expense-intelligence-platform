import { useEffect, useState } from 'react';
import { getSalary, saveSalary } from '../api/salary.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };

/**
 * Monthly salary (Phase 12), at the top of Salary & budgets. A change applies from the current
 * month onward (past months keep theirs) unless "all months" is ticked. Masked by the salary
 * privacy switch — the value isn't even placed in the input while hidden.
 */
export default function SalarySettings({ readOnly = false, onSaved }) {
  const { salaryHidden, toggleSalary } = usePrivacy();
  const [current, setCurrent] = useState(null);
  const [value, setValue] = useState('');
  const [allMonths, setAllMonths] = useState(false);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);

  function load(s) {
    setCurrent(s);
    setValue(s.salary == null ? '' : String(Number(s.salary)));
    setAllMonths(false);
  }

  useEffect(() => {
    getSalary().then(load).catch((e) => setError(e.message));
  }, []);

  if (!current) {
    return <div style={{ ...card, color: error ? 'oklch(0.5 0.15 25)' : MUTED }}>{error || 'Loading salary…'}</div>;
  }

  const saved = current.salary == null ? '' : String(Number(current.salary));
  const valid = Number(value) > 0;
  const changed = value !== saved || allMonths;
  const canSave = !readOnly && !busy && !salaryHidden && valid && changed;

  async function save(e) {
    e.preventDefault();
    if (!canSave) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      const updated = await saveSalary(Number(value), allMonths);
      load(updated);
      setMsg(allMonths || current.salary == null ? 'Saved — applies to every month.' : `Saved — applies from ${monthLabel(current.month)}.`);
      onSaved?.();
      setTimeout(() => setMsg(null), 3000);
    } catch (err) {
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to change the salary.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={save} style={card}>
      <h2 style={{ margin: '0 0 4px', fontSize: 18, fontWeight: 700 }}>Monthly salary</h2>
      <div style={{ fontSize: 13, color: MUTED, marginBottom: 12 }}>
        {current.salary == null
          ? 'Used for the salary card on the Overview and by the Advisor. Your first salary applies to every month.'
          : <>Changes apply from <strong>{monthLabel(current.month)}</strong> onward — earlier months keep the salary they had.</>}
      </div>

      {salaryHidden ? (
        <div style={{ display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap' }}>
          <div style={{ ...field, width: 'auto', minWidth: 180, color: MUTED }}>{MASK}</div>
          <button type="button" onClick={toggleSalary}
                  style={{ padding: '8px 14px', borderRadius: 8, fontSize: 13, fontWeight: 600, cursor: 'pointer',
                           border: '1px solid oklch(0.88 0.006 260)', background: '#fff' }}>
            Show to edit
          </button>
        </div>
      ) : (
        <div style={{ display: 'flex', gap: 14, alignItems: 'center', flexWrap: 'wrap' }}>
          <div style={{ position: 'relative', flex: '0 1 220px' }}>
            <span style={{ position: 'absolute', left: 10, top: 8, fontSize: 14, color: MUTED }}>₹</span>
            <input aria-label="Monthly salary" type="number" min="1" step="any" inputMode="decimal"
                   value={value} disabled={readOnly} placeholder="e.g. 100000"
                   onChange={(e) => setValue(e.target.value)} style={{ ...field, paddingLeft: 24 }} />
          </div>
          {current.salary != null && (
            <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13, color: MUTED }}>
              <input type="checkbox" checked={allMonths} disabled={readOnly} onChange={(e) => setAllMonths(e.target.checked)} />
              Use for all months (replaces earlier salaries)
            </label>
          )}
          {current.since && (
            <span style={{ fontSize: 12.5, color: MUTED }}>{fmtINR(Number(current.salary))} since {monthLabel(current.since)}</span>
          )}
        </div>
      )}

      <div style={{ marginTop: 14, display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap' }}>
        <button type="submit" disabled={!canSave}
                style={{ padding: '9px 18px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: canSave ? 'pointer' : 'default',
                         background: canSave ? 'oklch(0.55 0.12 150)' : 'oklch(0.9 0.01 150)',
                         color: canSave ? '#fff' : 'oklch(0.6 0.02 150)' }}>
          {busy ? 'Saving…' : 'Save salary'}
        </button>
        {readOnly && <span style={{ fontSize: 13, color: MUTED }}>Demo is read-only.</span>}
        {msg && <span style={{ fontSize: 13, fontWeight: 600, color: 'oklch(0.5 0.12 150)' }}>{msg}</span>}
        {error && <span role="alert" style={{ fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</span>}
      </div>
    </form>
  );
}
