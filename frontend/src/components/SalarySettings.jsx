import { useEffect, useState } from 'react';
import { getSalary, saveSalary } from '../api/salary.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import PlanCard, { PlanRow } from './PlanCard.jsx';
import { MUTED, card, field, mainButton, off, plainButton, small } from '../lib/ui.js';

/**
 * Monthly salary (Phase 12), at the top of Salary & budgets. A change applies from the current
 * month onward (past months keep theirs) unless "all months" is ticked. Masked by the salary
 * privacy switch — the value isn't even placed in the input while hidden.
 * Phase 14: the value shows first, and Edit opens this form in place. Until there's a salary it's open.
 */
export default function SalarySettings({ readOnly = false, onSaved }) {
  const { salaryHidden, toggleSalary } = usePrivacy();
  const [current, setCurrent] = useState(null);
  const [value, setValue] = useState('');
  const [allMonths, setAllMonths] = useState(false);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);
  const [editing, setEditing] = useState(false);
  const [back, setBack] = useState(false);          // the form was open just before

  function load(s) {
    setCurrent(s);
    setValue(s.salary == null ? '' : String(Number(s.salary)));
    setAllMonths(false);
  }

  useEffect(() => {
    getSalary().then(load).catch((e) => setError(e.message));
  }, []);

  if (!current) {
    return <div style={{ ...card, color: error ? 'var(--over)' : MUTED }}>{error || 'Loading salary…'}</div>;
  }

  if (readOnly || (current.salary != null && !editing)) {
    return (
      <PlanCard title="Monthly salary" msg={msg} back={back} onEdit={readOnly ? undefined : () => { setMsg(null); setEditing(true); }}>
        <PlanRow name="Each month" note={!salaryHidden && current.since && <span style={{ color: MUTED }}>since {monthLabel(current.since)}</span>}
                 value={current.salary == null ? null : salaryHidden ? MASK : fmtINR(Number(current.salary))} />
      </PlanCard>
    );
  }

  function close() {
    setEditing(false);
    setBack(true);
    setError(null);
  }

  const saved = current.salary == null ? '' : String(Number(current.salary));
  const valid = Number(value) > 0;
  const changed = value !== saved || allMonths;
  const canSave = !busy && !salaryHidden && valid && changed;

  async function save(e) {
    e.preventDefault();
    if (!canSave) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      const updated = await saveSalary(Number(value), allMonths);
      load(updated);
      setMsg(allMonths || current.salary == null ? 'Saved — applies to every month.' : `Saved — applies from ${monthLabel(current.month)}.`);
      close();
      onSaved?.();
      setTimeout(() => setMsg(null), 3000);
    } catch (err) {
      setError(err.message);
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
                  style={{ ...plainButton, ...small }}>
            Show to edit
          </button>
        </div>
      ) : (
        <div style={{ display: 'flex', gap: 14, alignItems: 'center', flexWrap: 'wrap' }}>
          <div style={{ position: 'relative', flex: '0 1 220px' }}>
            <span style={{ position: 'absolute', left: 10, top: 0, bottom: 0, display: 'flex', alignItems: 'center', fontSize: 14, color: MUTED }}>₹</span>
            <input aria-label="Monthly salary" type="number" min="1" step="any" inputMode="decimal"
                   value={value} placeholder="e.g. 100000"
                   onChange={(e) => setValue(e.target.value)} style={{ ...field, paddingLeft: 24 }} />
          </div>
          {current.salary != null && (
            <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13, color: MUTED }}>
              <input type="checkbox" checked={allMonths} onChange={(e) => setAllMonths(e.target.checked)} />
              Use for all months (replaces earlier salaries)
            </label>
          )}
          {current.since && (
            <span style={{ fontSize: 13, color: MUTED }}>{fmtINR(Number(current.salary))} since {monthLabel(current.since)}</span>
          )}
        </div>
      )}

      <div style={{ marginTop: 14, display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap' }}>
        <button type="submit" disabled={!canSave}
                style={{ ...mainButton, ...(canSave ? null : off) }}>
          {busy ? 'Saving…' : 'Save salary'}
        </button>
        {current.salary != null && !busy && (
          <button type="button" onClick={() => { load(current); close(); }} style={plainButton}>Cancel</button>
        )}
        {error && <span role="alert" style={{ fontSize: 13, color: 'var(--over)' }}>{error}</span>}
      </div>
    </form>
  );
}
