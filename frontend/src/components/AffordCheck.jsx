import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { checkAffordability } from '../api/advisor.js';
import { askQuery } from '../api/query.js';
import { fmtINR } from '../lib/format.js';
import { MASK, usePrivacy } from '../lib/privacy.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '14px 16px' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };
// Labels stay for screen readers; the placeholders say the same on screen, so the form is one row.
const srOnly = { position: 'absolute', width: 1, height: 1, padding: 0, margin: -1, overflow: 'hidden', clip: 'rect(0,0,0,0)', whiteSpace: 'nowrap', border: 0 };
const linkBtn = {
  padding: '6px 12px', borderRadius: 8, fontSize: 12.5, fontWeight: 600, cursor: 'pointer',
  border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.4 0.012 260)',
};

// Verdict chip colors keyed to the band the SERVER returned (never the model's prose).
const BAND = {
  COMFORTABLE: { bg: 'oklch(0.95 0.04 150)', fg: 'oklch(0.42 0.1 150)', text: 'Comfortable' },
  STRETCH: { bg: 'oklch(0.95 0.05 75)', fg: 'oklch(0.45 0.12 75)', text: 'Stretch' },
  POSTPONE: { bg: 'oklch(0.95 0.05 25)', fg: 'oklch(0.5 0.14 25)', text: 'Postpone' },
  PROFILE_INCOMPLETE: { bg: 'oklch(0.95 0.01 260)', fg: 'oklch(0.45 0.012 260)', text: 'Set your salary' },
};

/**
 * Can I afford it? (Phase 7, on Home since 13.2). The verdict and one line of why show in place;
 * the breakdown behind it, the server's note and the AI-written explanation sit behind "Why?",
 * so the check stays short on a phone. Every figure is the server's; this only formats.
 */
export default function AffordCheck() {
  const taxonomy = useApi('/api/taxonomy');
  const categories = taxonomy.data ? Object.keys(taxonomy.data) : [];
  const { salaryHidden } = usePrivacy();
  // Income-derived lines of the breakdown; essentials, spending and budgets aren't salary.
  const money = (v) => (salaryHidden ? MASK : fmtINR(v));
  const [amount, setAmount] = useState('');
  const [category, setCategory] = useState('');
  const [verdict, setVerdict] = useState(null);
  const [why, setWhy] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [narration, setNarration] = useState(null);
  const [narrating, setNarrating] = useState(false);

  async function check(e) {
    e.preventDefault();
    if (!(Number(amount) > 0) || busy) return;
    setBusy(true); setError(null); setVerdict(null); setNarration(null); setWhy(false);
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
  const incomplete = verdict?.band === 'PROFILE_INCOMPLETE';

  return (
    <section aria-label="Can I afford it?" style={card}>
      <h2 style={{ margin: '0 0 8px', fontSize: 16, fontWeight: 700 }}>Can I afford it?</h2>
      <form onSubmit={check} style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
        <div style={{ flex: '1 1 0', minWidth: 0 }}>
          <label style={srOnly} htmlFor="adv-amount">Amount (₹)</label>
          <input id="adv-amount" type="number" inputMode="numeric" min="0" step="1" value={amount} placeholder="Amount ₹"
                 onChange={(e) => setAmount(e.target.value)} style={field} />
        </div>
        <div style={{ flex: '1.7 1 0', minWidth: 0 }}>
          <label style={srOnly} htmlFor="adv-cat">Category (optional)</label>
          <select id="adv-cat" value={category} onChange={(e) => setCategory(e.target.value)} style={field}>
            <option value="">Any category</option>
            {categories.map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
        </div>
        <button type="submit" disabled={!(Number(amount) > 0) || busy}
                style={{ flex: 'none', padding: '9px 14px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: 'pointer', background: 'oklch(0.28 0.02 260)', color: '#fff',
                         opacity: !(Number(amount) > 0) || busy ? 0.5 : 1 }}>
          {busy ? 'Checking…' : 'Check'}
        </button>
      </form>

      {error && <div style={{ marginTop: 10, fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</div>}

      {verdict && (
        <div style={{ marginTop: 12 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
            <span aria-label="verdict" style={{ fontSize: 13, fontWeight: 700, padding: '4px 12px', borderRadius: 999, background: b.bg, color: b.fg }}>
              {b.text}
            </span>
            <span style={{ fontSize: 13.5, color: 'oklch(0.34 0.01 260)' }}>
              {incomplete ? 'Set your salary on Plan to get a verdict.' : roomLine(verdict, money)}
            </span>
          </div>
          {!incomplete && (
            <button type="button" aria-expanded={why} onClick={() => setWhy((w) => !w)}
                    style={{ ...linkBtn, marginTop: 10 }}>
              {why ? 'Hide why' : 'Why?'}
            </button>
          )}
          {why && (
            <div style={{ marginTop: 10 }}>
              <div style={{ fontSize: 13, color: 'oklch(0.34 0.01 260)', lineHeight: 1.7 }}>
                <Row k="Income" v={money(verdict.incomeUsed)} />
                <Row k="− Essentials, average month" v={fmtINR(verdict.essentialAvgMonthly)} />
                <Row k="− Savings target" v={money(verdict.savingsTargetMonthly)} />
                <Row k="− Already spent (non-essential, this month)" v={fmtINR(verdict.discretionarySpentThisMonth)} />
                <Row k="= Room left this month" v={money(verdict.roomBefore)} strong />
                {verdict.categoryRoom != null && <Row k="Category budget left" v={fmtINR(verdict.categoryRoom)} />}
                <Row k="After this purchase" v={money(verdict.roomAfter)} />
                {verdict.similarMonths > 0 && (
                  <div style={{ marginTop: 6, fontSize: 12.5, color: MUTED }}>
                    You've spent {fmtINR(verdict.similarTotal)} in {verdict.category} over the last {verdict.similarMonths} month(s).
                  </div>
                )}
              </div>
              <div style={{ marginTop: 10, fontSize: 13, color: 'oklch(0.4 0.01 260)' }}>{verdict.note}</div>
              <button type="button" onClick={explain} disabled={narrating} style={{ ...linkBtn, marginTop: 10 }}>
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
      )}
    </section>
  );
}

/** The one line of why: what's left of this month's room after the purchase (salary-derived). */
function roomLine(verdict, money) {
  const after = Number(verdict.roomAfter);
  return after >= 0
    ? <>{money(after)} of room left this month after it</>
    : <>{money(-after)} more than this month's room</>;
}

function Row({ k, v, strong }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, fontWeight: strong ? 700 : 400,
                  borderTop: strong ? '1px solid oklch(0.93 0.004 260)' : 'none', paddingTop: strong ? 4 : 0 }}>
      <span>{k}</span><span style={{ fontVariantNumeric: 'tabular-nums' }}>{v}</span>
    </div>
  );
}
