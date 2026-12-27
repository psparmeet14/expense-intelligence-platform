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
  PROFILE_INCOMPLETE: { bg: 'oklch(0.95 0.01 260)', fg: 'oklch(0.45 0.012 260)', text: 'Not set up' },
};

/**
 * Can I afford it? (Phase 7, on Home since 13.2). The verdict and one line of why show in place;
 * the breakdown behind it, the server's note and the AI-written explanation sit behind "Why?",
 * so the check stays short on a phone. Every figure is the server's; this only formats.
 *
 * Phase 13.3: the room is this month's flexible money left, the figure Home shows. The one line
 * of why is what's safe a day after the purchase. "Pay from" (shown once a set-aside has money in
 * it) lets a set-aside cover what it can; when there's too little room and a set-aside could
 * cover it, the check offers to pay from it.
 */
export default function AffordCheck() {
  const taxonomy = useApi('/api/taxonomy');
  const categories = taxonomy.data ? Object.keys(taxonomy.data) : [];
  const setAsides = useApi('/api/set-asides');
  const payable = (setAsides.data?.items || []).filter((i) => Number(i.balance) > 0);
  const { salaryHidden } = usePrivacy();
  // Salary-derived lines of the breakdown; commitments, set-asides and spending aren't salary.
  const money = (v) => (salaryHidden ? MASK : fmtINR(v));
  const [amount, setAmount] = useState('');
  const [category, setCategory] = useState('');
  const [payFrom, setPayFrom] = useState('');
  const [verdict, setVerdict] = useState(null);
  const [why, setWhy] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [narration, setNarration] = useState(null);
  const [narrating, setNarrating] = useState(false);

  async function check(e, from = payFrom) {
    e?.preventDefault();
    if (!(Number(amount) > 0) || busy) return;
    setBusy(true); setError(null); setVerdict(null); setNarration(null); setWhy(false);
    try {
      setVerdict(await checkAffordability(Number(amount), category || null, from ? Number(from) : null));
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function explain() {
    setNarrating(true); setNarration(null);
    try {
      const from = verdict?.setAside ? ` paying from my ${verdict.setAside.name} set-aside` : '';
      const q = `Should I buy ${category || 'this'} for ₹${Number(amount)}${from}?`;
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
      {payable.length > 0 && (
        <div style={{ display: 'flex', gap: 8, alignItems: 'center', marginTop: 8 }}>
          <label htmlFor="adv-from" style={{ fontSize: 13, color: MUTED, flex: 'none' }}>Pay from</label>
          <select id="adv-from" value={payFrom} onChange={(e) => setPayFrom(e.target.value)} style={{ ...field, flex: '1 1 0' }}>
            <option value="">This month's money</option>
            {payable.map((i) => <option key={i.id} value={i.id}>{i.name} ({fmtINR(Number(i.balance))})</option>)}
          </select>
        </div>
      )}

      {error && <div style={{ marginTop: 10, fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</div>}

      {verdict && (
        <div style={{ marginTop: 12 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
            <span aria-label="verdict" style={{ fontSize: 13, fontWeight: 700, padding: '4px 12px', borderRadius: 999, background: b.bg, color: b.fg }}>
              {b.text}
            </span>
            <span style={{ fontSize: 13.5, color: 'oklch(0.34 0.01 260)' }}>
              {incomplete ? 'Set your salary and monthly commitments on Plan to get a verdict.' : roomLine(verdict, money)}
            </span>
          </div>
          {verdict.couldCover && (
            <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap', marginTop: 8, fontSize: 13.5 }}>
              <span>Your {verdict.couldCover.name} set-aside ({fmtINR(Number(verdict.couldCover.balance))}) could cover it.</span>
              <button type="button" style={linkBtn} disabled={busy}
                      onClick={() => { setPayFrom(String(verdict.couldCover.id)); check(null, String(verdict.couldCover.id)); }}>
                Pay from {verdict.couldCover.name}
              </button>
            </div>
          )}
          {!incomplete && (
            <button type="button" aria-expanded={why} onClick={() => setWhy((w) => !w)}
                    style={{ ...linkBtn, marginTop: 10 }}>
              {why ? 'Hide why' : 'Why?'}
            </button>
          )}
          {why && (
            <div style={{ marginTop: 10 }}>
              <div style={{ fontSize: 13, color: 'oklch(0.34 0.01 260)', lineHeight: 1.7 }}>
                <Row k="Salary" v={money(verdict.salary)} />
                <Row k="− Commitments" v={fmtINR(verdict.commitments)} />
                <Row k="− Set-asides" v={fmtINR(verdict.setAsides)} />
                <Row k="= Flexible money" v={money(verdict.flexible)} strong />
                <Row k="− Everyday spending so far" v={fmtINR(verdict.everydaySpent)} />
                {verdict.overCommitments?.map((o) => <Row key={o.category} k={`− ${o.category}, above its commitment`} v={fmtINR(Number(o.amount))} />)}
                <Row k="= Left this month" v={money(verdict.roomBefore)} strong />
                {verdict.setAside && (
                  <Row k={`From your ${verdict.setAside.name} set-aside`} v={fmtINR(verdict.fromSetAside)} />
                )}
                <Row k="− This purchase" v={fmtINR(Number(verdict.rest))} />
                <Row k="= After it" v={money(verdict.roomAfter)} strong />
                {verdict.categoryRoom != null && <Row k={`${verdict.category} budget left`} v={fmtINR(verdict.categoryRoom)} />}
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

/**
 * The one line of why: what's safe a day after the purchase (salary-derived), or the set-aside
 * that covers it. Set-aside balances aren't salary, so they show while salary is hidden.
 */
function roomLine(verdict, money) {
  const after = Number(verdict.roomAfter);
  const sa = verdict.setAside;
  if (sa && verdict.coveredBySetAside) return <>Your {sa.name} set-aside ({fmtINR(Number(sa.balance))}) covers it.</>;
  const days = `${verdict.daysLeft} ${verdict.daysLeft === 1 ? 'day' : 'days'}`;
  const part = sa && Number(verdict.fromSetAside) > 0 ? <>{fmtINR(Number(verdict.fromSetAside))} from {sa.name}; </> : null;
  return after >= 0
    ? <>{part}after it, {money(Number(verdict.perDayAfter))} a day for {days}</>
    : <>{part}{money(-after)} more than what's left this month</>;
}

function Row({ k, v, strong }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, fontWeight: strong ? 700 : 400,
                  borderTop: strong ? '1px solid oklch(0.93 0.004 260)' : 'none', paddingTop: strong ? 4 : 0 }}>
      <span>{k}</span><span style={{ fontVariantNumeric: 'tabular-nums' }}>{v}</span>
    </div>
  );
}
