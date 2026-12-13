import { useEffect, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { checkAffordability, getHealth, getInsights } from '../api/advisor.js';
import { getProfile, updateProfile } from '../api/profile.js';
import { getSalary } from '../api/salary.js';
import { askQuery } from '../api/query.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const cardLabel = { fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };
const label = { display: 'block', fontSize: 11, fontWeight: 600, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, marginBottom: 5 };

// Verdict chip colors keyed to the band the SERVER returned (never the model's prose).
const BAND = {
  COMFORTABLE: { bg: 'oklch(0.95 0.04 150)', fg: 'oklch(0.42 0.1 150)', text: 'Comfortable' },
  STRETCH: { bg: 'oklch(0.95 0.05 75)', fg: 'oklch(0.45 0.12 75)', text: 'Stretch' },
  POSTPONE: { bg: 'oklch(0.95 0.05 25)', fg: 'oklch(0.5 0.14 25)', text: 'Postpone' },
  PROFILE_INCOMPLETE: { bg: 'oklch(0.95 0.01 260)', fg: 'oklch(0.45 0.012 260)', text: 'Set your salary' },
};

/** Up to one decimal, as the server sends it (19.6%, 20%) — rounding 19.6 to "20%" would read as the target. */
function pct(v) { return v == null ? '—' : `${Number(Number(v).toFixed(1))}%`; }

export default function Advisor({ readOnly = false, onSaved }) {
  const [version, setVersion] = useState(0);   // bump to refetch health/insights after a profile save
  const health = useApi('/api/advisor/health', version);
  const insights = useApi('/api/advisor/insights', version);
  const taxonomy = useApi('/api/taxonomy');
  const categories = taxonomy.data ? Object.keys(taxonomy.data) : [];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <HealthHeader data={health.data} loading={health.loading} />
      <AffordabilityWidget categories={categories} />
      <Insights data={insights.data} />
      <ProfileCard readOnly={readOnly} onSaved={() => { setVersion((v) => v + 1); onSaved?.(); }} />
      <div style={{ fontSize: 12, color: MUTED, textAlign: 'center' }}>
        Guidance from your own recorded data — rules of thumb, not professional financial advice.
      </div>
    </div>
  );
}

function HealthHeader({ data, loading }) {
  const { salaryHidden } = usePrivacy();
  if (loading) return <div style={{ ...card, color: MUTED }}>Loading your financial health…</div>;
  const s = data?.savings;
  const recap = data?.spending;
  const stat = (title, value, sub) => (
    <div style={card}>
      <div style={cardLabel}>{title}</div>
      <div style={{ fontSize: 24, fontWeight: 700, marginTop: 6 }}>{value}</div>
      {sub && <div style={{ fontSize: 12.5, color: MUTED, marginTop: 2 }}>{sub}</div>}
    </div>
  );
  const essential = recap?.essentialTotal ?? 0;
  const discretionary = recap?.discretionaryTotal ?? 0;
  const total = Number(essential) + Number(discretionary);
  const essPct = total > 0 ? Math.round((Number(essential) / total) * 100) : 0;

  return (
    <div>
      <h2 style={{ margin: '0 0 12px', fontSize: 18, fontWeight: 700 }}>Financial health</h2>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 14 }}>
        {s?.profileComplete
          ? stat(s.windowMonths ? `Savings rate · last ${s.windowMonths} ${s.windowMonths === 1 ? 'month' : 'months'}` : 'Savings rate',
              salaryHidden ? '•••' : pct(s.actualSavingsRatePct),
              salaryHidden ? 'hidden with your salary'
                : `investments count as kept · target ${pct(s.targetSavingsRatePct)}${s.benchmarkRatePct != null ? ` · guideline ~${pct(s.benchmarkRatePct)}` : ''}`)
          : stat('Savings rate', '—', 'set your salary on Salary & budgets')}
        {stat('Emergency fund', s?.emergencyFundMonths != null ? `${Number(s.emergencyFundMonths).toFixed(1)} mo` : '—',
          s?.emergencyFundMonths != null ? 'of essential spending covered' : 'add liquid savings to see this')}
        {stat('Essential vs discretionary', total > 0 ? `${essPct}% / ${100 - essPct}%` : '—',
          total > 0 ? `${fmtINR(essential)} essential · ${fmtINR(discretionary)} discretionary` : 'last 6 months')}
      </div>
    </div>
  );
}

function AffordabilityWidget({ categories }) {
  const { salaryHidden } = usePrivacy();
  // Income-derived lines of the breakdown; essentials, spending and budgets aren't salary.
  const money = (v) => (salaryHidden ? MASK : fmtINR(v));
  const [amount, setAmount] = useState('');
  const [category, setCategory] = useState('');
  const [verdict, setVerdict] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [narration, setNarration] = useState(null);
  const [narrating, setNarrating] = useState(false);

  async function check(e) {
    e.preventDefault();
    if (!(Number(amount) > 0) || busy) return;
    setBusy(true); setError(null); setVerdict(null); setNarration(null);
    try {
      setVerdict(await checkAffordability(Number(amount), category || null));
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function explain() {
    setNarrating(true); setNarration(null);
    try {
      const q = `Should I buy ${category || 'this'} for ₹${Number(amount)}?`;
      const r = await askQuery(q);
      setNarration(r.answer);
    } catch (err) {
      // The verdict above is computed without the LLM; only this narration needs it. A 503's
      // detail says why it's unavailable (no LLM configured, or the provider is down).
      setNarration(err.status === 429 ? 'Rate limit reached — try again shortly.' : err.message);
    } finally {
      setNarrating(false);
    }
  }

  const b = verdict ? BAND[verdict.band] : null;

  return (
    <div style={card}>
      <h2 style={{ margin: '0 0 4px', fontSize: 18, fontWeight: 700 }}>Can I afford it?</h2>
      <div style={{ fontSize: 13, color: MUTED, marginBottom: 12 }}>
        The verdict is computed from your income, budgets, and this month's spending.
      </div>
      <form onSubmit={check} style={{ display: 'flex', gap: 10, flexWrap: 'wrap', alignItems: 'flex-end' }}>
        <div style={{ flex: '1 1 140px' }}>
          <label style={label} htmlFor="adv-amount">Amount (₹)</label>
          <input id="adv-amount" type="number" min="0" step="1" value={amount} placeholder="e.g. 40000"
                 onChange={(e) => setAmount(e.target.value)} style={field} />
        </div>
        <div style={{ flex: '1 1 160px' }}>
          <label style={label} htmlFor="adv-cat">Category (optional)</label>
          <select id="adv-cat" value={category} onChange={(e) => setCategory(e.target.value)} style={field}>
            <option value="">— any —</option>
            {categories.map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
        </div>
        <button type="submit" disabled={!(Number(amount) > 0) || busy}
                style={{ padding: '9px 18px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: 'pointer', background: 'oklch(0.28 0.02 260)', color: '#fff',
                         opacity: !(Number(amount) > 0) || busy ? 0.5 : 1 }}>
          {busy ? 'Checking…' : 'Check'}
        </button>
      </form>

      {error && <div style={{ marginTop: 10, fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</div>}

      {verdict && (
        <div style={{ marginTop: 14 }}>
          <span aria-label="verdict" style={{ fontSize: 13, fontWeight: 700, padding: '4px 12px', borderRadius: 999, background: b.bg, color: b.fg }}>
            {b.text}
          </span>
          {verdict.band !== 'PROFILE_INCOMPLETE' && (
            <div style={{ marginTop: 12, fontSize: 13, color: 'oklch(0.34 0.01 260)', lineHeight: 1.7 }}>
              <Row k="Income" v={money(verdict.incomeUsed)} />
              <Row k="− Essentials, average month" v={fmtINR(verdict.essentialAvgMonthly)} />
              <Row k="− Savings target" v={money(verdict.savingsTargetMonthly)} />
              <Row k="− Already spent (non-essential, this month)" v={fmtINR(verdict.discretionarySpentThisMonth)} />
              <Row k="= Room left this month" v={money(verdict.roomBefore)} strong />
              {verdict.categoryRoom != null && (
                <Row k={`Category budget left`} v={fmtINR(verdict.categoryRoom)} />
              )}
              <Row k="After this purchase" v={money(verdict.roomAfter)} />
              {verdict.similarMonths > 0 && (
                <div style={{ marginTop: 6, fontSize: 12.5, color: MUTED }}>
                  You've spent {fmtINR(verdict.similarTotal)} in {verdict.category} over the last {verdict.similarMonths} month(s).
                </div>
              )}
            </div>
          )}
          <div style={{ marginTop: 10, fontSize: 13, color: 'oklch(0.4 0.01 260)' }}>{verdict.note}</div>
          <button type="button" onClick={explain} disabled={narrating}
                  style={{ marginTop: 10, padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600,
                           cursor: 'pointer', border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.4 0.012 260)' }}>
            {narrating ? 'Thinking…' : 'Explain in words'}
          </button>
          {narration && (
            <div style={{ marginTop: 10, fontSize: 13.5, lineHeight: 1.6, color: salaryHidden ? MUTED : 'oklch(0.3 0.01 260)' }}>
              {salaryHidden ? 'Explanation hidden — it quotes your salary. Show salary to read it.' : narration}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

function Row({ k, v, strong }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, fontWeight: strong ? 700 : 400,
                  borderTop: strong ? '1px solid oklch(0.93 0.004 260)' : 'none', paddingTop: strong ? 4 : 0 }}>
      <span>{k}</span><span style={{ fontVariantNumeric: 'tabular-nums' }}>{v}</span>
    </div>
  );
}

const SEV = {
  alert: { border: 'oklch(0.85 0.05 25)', bg: 'oklch(0.98 0.02 25)' },
  warn: { border: 'oklch(0.88 0.05 75)', bg: 'oklch(0.98 0.02 75)' },
  info: { border: 'oklch(0.9 0.006 260)', bg: '#fff' },
};

function Insights({ data }) {
  const { salaryHidden } = usePrivacy();
  if (!data) return null;
  return (
    <div>
      <h2 style={{ margin: '0 0 12px', fontSize: 18, fontWeight: 700 }}>This month — what to watch</h2>
      {data.length === 0 ? (
        <div style={{ ...card, color: MUTED }}>Nothing flagged — you're on track this month. 🎉</div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          {data.map((it, i) => {
            const s = SEV[it.severity] || SEV.info;
            return (
              <div key={i} style={{ border: `1px solid ${s.border}`, background: s.bg, borderRadius: 10, padding: '12px 14px' }}>
                <div style={{ fontSize: 11, fontWeight: 700, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED }}>
                  {it.type.replace(/_/g, ' ')}
                </div>
                <div style={{ fontSize: 14, marginTop: 3 }}>
                  {salaryHidden && it.type === 'SAVINGS_GAP' ? 'Hidden with your salary' : it.title}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

function ProfileCard({ readOnly, onSaved }) {
  const { salaryHidden } = usePrivacy();
  const [salary, setSalary] = useState(null);
  const [form, setForm] = useState(null);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    getSalary().then(setSalary).catch(() => setSalary(null));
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
          ? <>Salary: <strong>{salaryHidden ? MASK : fmtINR(Number(salary.salary))}</strong>{salary.since && !salaryHidden ? ` since ${monthLabel(salary.since)}` : ''} — change it on Salary &amp; budgets.</>
          : <>Set your salary on Salary &amp; budgets — it's required for advice.</>}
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
