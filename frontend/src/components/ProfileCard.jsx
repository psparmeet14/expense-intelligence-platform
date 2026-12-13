import { useEffect, useState } from 'react';
import { getProfile, updateProfile } from '../api/profile.js';
import { getSalary } from '../api/salary.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };
const label = { display: 'block', fontSize: 11, fontWeight: 600, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, marginBottom: 5 };

/**
 * The profile the Advisor uses (Phase 7, on Plan since 13.2): birth year, savings target and
 * liquid savings. `refreshKey` re-reads the salary line after the salary form saves.
 */
export default function ProfileCard({ readOnly, onSaved, refreshKey = 0 }) {
  const { salaryHidden } = usePrivacy();
  const [salary, setSalary] = useState(null);
  const [form, setForm] = useState(null);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    getSalary().then(setSalary).catch(() => setSalary(null));
  }, [refreshKey]);

  useEffect(() => {
    getProfile().then((p) => setForm({
      birthYear: p.birthYear ?? '',
      savingsTargetPct: p.savingsTargetPct ?? 20,
      liquidSavings: p.liquidSavings ?? '',
      version: p.version,
    })).catch((e) => setError(e.message));
  }, []);

  if (!form) return <div style={{ ...card, color: MUTED }}>Loading profile…</div>;

  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });

  async function save(e) {
    e.preventDefault();
    if (readOnly || busy) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      const updated = await updateProfile({
        birthYear: form.birthYear === '' ? null : Number(form.birthYear),
        savingsTargetPct: Number(form.savingsTargetPct),
        liquidSavings: form.liquidSavings === '' ? null : Number(form.liquidSavings),
        version: form.version,
      });
      setForm({ ...form, version: updated.version });
      setMsg('Saved.');
      onSaved?.();
      setTimeout(() => setMsg(null), 2500);
    } catch (err) {
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to edit the profile.'
        : err.status === 409 ? 'Someone changed the profile — reload and retry.' : err.message);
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
          <label style={label}>Birth year</label>
          <input type="number" min="1900" value={form.birthYear} onChange={set('birthYear')} style={field} disabled={readOnly} />
        </div>
        <div>
          <label style={label}>Savings target (%)</label>
          <input type="number" min="0" max="100" value={form.savingsTargetPct} onChange={set('savingsTargetPct')} style={field} disabled={readOnly} />
        </div>
        <div>
          <label style={label}>Liquid savings (₹, optional)</label>
          <input type="number" min="0" value={form.liquidSavings} onChange={set('liquidSavings')} style={field} disabled={readOnly} />
        </div>
      </div>
      <div style={{ marginTop: 14, display: 'flex', gap: 12, alignItems: 'center' }}>
        <button type="submit" disabled={readOnly || busy}
                style={{ padding: '9px 18px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: readOnly || busy ? 'default' : 'pointer',
                         background: readOnly ? 'oklch(0.9 0.01 150)' : 'oklch(0.55 0.12 150)',
                         color: readOnly ? 'oklch(0.6 0.02 150)' : '#fff' }}>
          {busy ? 'Saving…' : 'Save profile'}
        </button>
        {readOnly && <span style={{ fontSize: 13, color: MUTED }}>Demo is read-only.</span>}
        {msg && <span style={{ fontSize: 13, fontWeight: 600, color: 'oklch(0.5 0.12 150)' }}>{msg}</span>}
        {error && <span style={{ fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</span>}
      </div>
    </form>
  );
}
