import { useEffect, useState } from 'react';
import { getProfile, updateProfile } from '../api/profile.js';
import { getSalary } from '../api/salary.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';
import PlanCard, { PlanRow } from './PlanCard.jsx';
import { MUTED, card, field, mainButton, off, plainButton } from '../lib/ui.js';

const label = { display: 'block', fontSize: 12, fontWeight: 600, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, marginBottom: 5 };

const asForm = (p) => ({ birthYear: p.birthYear ?? '', savingsTargetPct: p.savingsTargetPct ?? 20, liquidSavings: p.liquidSavings ?? '', version: p.version });

/**
 * The profile the Advisor uses (Phase 7, on Plan since 13.2): birth year, savings target and
 * liquid savings. `refreshKey` re-reads the salary line after the salary form saves.
 * Phase 14: the values show first, and Edit opens this form in place. It's open until something is set.
 */
export default function ProfileCard({ readOnly, onSaved, refreshKey = 0 }) {
  const { salaryHidden } = usePrivacy();
  const [salary, setSalary] = useState(null);
  const [saved, setSaved] = useState(null);
  const [form, setForm] = useState(null);
  const [editing, setEditing] = useState(false);
  const [back, setBack] = useState(false);          // the form was open just before
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    getSalary().then(setSalary).catch(() => setSalary(null));
  }, [refreshKey]);

  useEffect(() => {
    getProfile().then((p) => {
      setSaved(asForm(p));
      setForm(asForm(p));
      setEditing(p.birthYear == null && p.liquidSavings == null);
    }).catch((e) => setError(e.message));
  }, []);

  if (!form) return <div style={{ ...card, color: error ? 'var(--over)' : MUTED }}>{error || 'Loading profile…'}</div>;

  if (readOnly || !editing) {
    return (
      <PlanCard title="Your profile" msg={msg} back={back} onEdit={readOnly ? undefined : () => { setMsg(null); setEditing(true); }}>
        <PlanRow name="Birth year" value={saved.birthYear === '' ? null : saved.birthYear} />
        <PlanRow name="Savings target" value={`${Number(saved.savingsTargetPct)}% of your salary`} />
        <PlanRow name="Liquid savings" value={saved.liquidSavings === '' ? null : fmtINR(Number(saved.liquidSavings))} />
      </PlanCard>
    );
  }

  function close(values) {
    setForm(values);
    setEditing(false);
    setBack(true);
    setError(null);
  }

  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });

  async function save(e) {
    e.preventDefault();
    if (busy) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      const updated = await updateProfile({
        birthYear: form.birthYear === '' ? null : Number(form.birthYear),
        savingsTargetPct: Number(form.savingsTargetPct),
        liquidSavings: form.liquidSavings === '' ? null : Number(form.liquidSavings),
        version: form.version,
      });
      setSaved(asForm(updated));
      close(asForm(updated));
      setMsg('Saved.');
      onSaved?.();
      setTimeout(() => setMsg(null), 2500);
    } catch (err) {
      setError(err.status === 409 ? 'Someone changed the profile — reload and retry.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={save} style={card}>
      <h2 style={{ margin: '0 0 4px', fontSize: 18, fontWeight: 700 }}>Your profile</h2>
      <div style={{ fontSize: 13, color: MUTED, marginBottom: 12 }}>
        The advisor uses these with your salary to judge affordability and savings.{' '}
        {salary?.salary != null
          ? <>Salary: <strong>{salaryHidden ? MASK : fmtINR(Number(salary.salary))}</strong>{salary.since && !salaryHidden ? ` since ${monthLabel(salary.since)}` : ''}.</>
          : <>Set your salary above — it's required for advice.</>}
      </div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 14 }}>
        <div>
          <label style={label} htmlFor="profile-birthYear">Birth year</label>
          <input type="number" min="1900" id="profile-birthYear" value={form.birthYear} onChange={set('birthYear')} style={field} />
        </div>
        <div>
          <label style={label} htmlFor="profile-savingsTargetPct">Savings target (%)</label>
          <input type="number" min="0" max="100" id="profile-savingsTargetPct" value={form.savingsTargetPct} onChange={set('savingsTargetPct')} style={field} />
        </div>
        <div>
          <label style={label} htmlFor="profile-liquidSavings">Liquid savings (₹, optional)</label>
          <input type="number" min="0" id="profile-liquidSavings" value={form.liquidSavings} onChange={set('liquidSavings')} style={field} />
        </div>
      </div>
      <div style={{ marginTop: 14, display: 'flex', gap: 12, alignItems: 'center' }}>
        <button type="submit" disabled={busy}
                style={{ ...mainButton, ...(busy ? off : null) }}>
          {busy ? 'Saving…' : 'Save profile'}
        </button>
        {!busy && <button type="button" onClick={() => close(saved)} style={plainButton}>Cancel</button>}
        {error && <span style={{ fontSize: 13, color: 'var(--over)' }}>{error}</span>}
      </div>
    </form>
  );
}
