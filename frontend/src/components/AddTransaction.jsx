import { useEffect, useRef, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { createTransaction, suggestCategory } from '../api/entry.js';
import { suggestSplit } from '../api/split.js';
import SubcategorySelect from './SubcategorySelect.jsx';
import { fmtINR } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const TXN_TYPES = ['expense', 'income', 'investment', 'transfer'];
const SUGGEST_TIMEOUT_MS = 800;   // spec §3 budget; then degrade to manual
const SUGGEST_DEBOUNCE_MS = 600;
const SPLIT_TIMEOUT_MS = 4000;    // item extraction (structured output) is a bigger call than a category suggest

const label = { display: 'block', fontSize: 11, fontWeight: 600, letterSpacing: '.05em', textTransform: 'uppercase', color: MUTED, marginBottom: 5 };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };

const today = () => new Date().toISOString().slice(0, 10);

/** Integer paise — exact money math client-side (mirrors the server's BigDecimal gate). */
const paise = (v) => Math.round(Number(v || 0) * 100);

/** Client-side mirror of the backend split pre-filter: ≥2 "(amount)" groups, or '+' with digits both sides. */
function looksMultiItem(desc) {
  if (!desc) return false;
  if ((desc.match(/\(\s*\d[\d.,]*\s*\)/g) || []).length >= 2) return true;
  const parts = desc.split('+');
  for (let i = 0; i + 1 < parts.length; i++) {
    if (/\d/.test(parts[i]) && /\d/.test(parts[i + 1])) return true;
  }
  return false;
}

/**
 * Phase 3 entry form — the app's first create path. Live suggest is suggest-only: it
 * pre-selects a strong category or offers ranked chips, always editable, and degrades
 * silently to manual on any LLM failure/timeout. The server re-validates everything.
 *
 * Phase 13.3: an expense can be paid from a set-aside ("Pay from", shown once one exists). It
 * draws that balance down instead of this month's money; what the balance can't cover is
 * everyday spending, which the server works out.
 */
export default function AddTransaction({ onCreated, readOnly = false }) {
  const taxonomyRes = useApi('/api/taxonomy');
  const taxonomy = taxonomyRes.data;
  const categories = taxonomy ? Object.keys(taxonomy) : [];
  const setAsides = useApi('/api/set-asides').data?.items ?? [];

  const [date, setDate] = useState(today());
  const [amount, setAmount] = useState('');
  const [description, setDescription] = useState('');
  const [txnType, setTxnType] = useState('expense');
  const [category, setCategory] = useState('');
  const [subcategory, setSubcategory] = useState(null);
  const [merchant, setMerchant] = useState('');
  const [payFrom, setPayFrom] = useState('');                // Phase 13.3: a set-aside id, or '' for this month
  const [acceptedSource, setAcceptedSource] = useState(null);  // origin of an accepted suggestion: 'RULE' | 'LLM' | null (manual)
  const [chips, setChips] = useState([]);                  // ranked options when not pre-selected
  const [splitItems, setSplitItems] = useState(null);      // Phase 5: proposed line items, or null
  const [useSplit, setUseSplit] = useState(true);          // the one-tap toggle (on by default)
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [toast, setToast] = useState(null);

  // refs so the async suggest callback reads the latest values without re-subscribing
  const srcRef = useRef(acceptedSource); srcRef.current = acceptedSource;
  const catRef = useRef(category); catRef.current = category;

  // Debounced live suggest on the description; 800ms budget, then degrade.
  useEffect(() => {
    const desc = description.trim();
    setChips([]);
    if (desc.length < 3) return undefined;
    const ctrl = new AbortController();
    const debounce = setTimeout(() => {
      const timeout = setTimeout(() => ctrl.abort(), SUGGEST_TIMEOUT_MS);
      suggestCategory(desc, ctrl.signal)
        .then((r) => {
          clearTimeout(timeout);
          const top = r.suggestions && r.suggestions[0];
          // pre-select only for strong/rule hits, and only if the user hasn't chosen manually
          if (r.preselect && top && (catRef.current === '' || srcRef.current)) {
            setCategory(top.category);
            setSubcategory(top.subcategory ?? null);
            setAcceptedSource(r.source);   // RULE or LLM — the true origin, preserved
            setChips([]);
          } else {
            // stash the response source on each chip so acceptance records the true origin
            setChips((r.suggestions || []).map((s) => ({ ...s, source: r.source })));
          }
        })
        .catch(() => setChips([]));   // timeout/failure → stay manual, never error
    }, SUGGEST_DEBOUNCE_MS);
    return () => { clearTimeout(debounce); ctrl.abort(); };
  }, [description]);

  // Phase 5 fast-follow: propose a line-item split when the description is multi-item and a
  // category is known (needed for subcategory context). Depends on description + category only —
  // the extractor never sees the amount; the balance is checked client-side below.
  useEffect(() => {
    const desc = description.trim();
    setSplitItems(null);
    if (!looksMultiItem(desc) || !category) return undefined;
    const ctrl = new AbortController();
    const debounce = setTimeout(() => {
      const timeout = setTimeout(() => ctrl.abort(), SPLIT_TIMEOUT_MS);
      suggestSplit(desc, category, ctrl.signal)
        .then((r) => {
          clearTimeout(timeout);
          setSplitItems(r.items && r.items.length >= 2 ? r.items : null);
          setUseSplit(true);
        })
        .catch(() => setSplitItems(null));   // failure/timeout → no proposal, never error
    }, SUGGEST_DEBOUNCE_MS);
    return () => { clearTimeout(debounce); ctrl.abort(); };
  }, [description, category]);

  function acceptChip(s) {
    setCategory(s.category);
    setSubcategory(s.subcategory ?? null);
    setAcceptedSource(s.source ?? 'LLM');   // chips are LLM-ranked; keep their origin
    setChips([]);
  }

  function chooseCategoryManually(value) {
    setCategory(value);
    setSubcategory(null);
    setAcceptedSource(null);   // manual → HUMAN on the server
  }

  const valid = !readOnly && Number(amount) > 0 && category !== '' && date !== '' && date <= today();

  // The one-tap offer appears only when the proposed items already sum to the amount exactly
  // (integer paise). If they don't, we simply don't offer — the row saves plain, no friction.
  const splitBalanced = splitItems != null && splitItems.length >= 2 && Number(amount) > 0
    && paise(amount) === splitItems.reduce((s, i) => s + paise(i.amount), 0);
  const willSplit = useSplit && splitBalanced;

  const fromSetAside = txnType === 'expense' && payFrom !== '' ? setAsides.find((a) => String(a.id) === payFrom) : null;

  async function submit(e) {
    e.preventDefault();
    if (!valid || busy) return;
    setBusy(true);
    setError(null);
    try {
      await createTransaction({
        date,
        amount: Number(amount),
        txnType,
        category,
        subcategory: subcategory || null,
        merchant: merchant.trim() || null,
        description: description.trim() || null,
        suggestionSource: acceptedSource,   // 'RULE' | 'LLM' | null (manual → HUMAN)
        // Phase 5 fast-follow: the confirmed split, only when balanced + toggled on. Server re-checks.
        items: willSplit
          ? splitItems.map((i) => ({ label: i.label, amount: i.amount, subcategory: i.subcategory ?? null }))
          : undefined,
        setAsideId: fromSetAside ? fromSetAside.id : null,
      });
      const note = `Added ₹${Number(amount).toLocaleString('en-IN')} · ${category}${willSplit ? ` · ${splitItems.length} items` : ''}`
        + (fromSetAside ? ` · from ${fromSetAside.name}` : '');
      setToast(note);
      // reset for rapid multi-entry; keep date + txnType (usually the same in a session)
      setAmount(''); setDescription(''); setCategory(''); setSubcategory(null);
      setMerchant(''); setAcceptedSource(null); setChips([]); setSplitItems(null); setUseSplit(true); setPayFrom('');
      onCreated?.(note);   // the dashboard re-fetches (and the add sheet closes, showing this note)
      setTimeout(() => setToast(null), 2600);
    } catch (err) {
      // 403 = the demo role hit the server-side write gate (the disabled UI is advisory only).
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to add transactions.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  const suggestedTag = acceptedSource && category
    ? <span style={{ marginLeft: 8, fontSize: 11, fontWeight: 600, color: 'oklch(0.5 0.13 255)' }}>· suggested</span>
    : null;

  return (
    <div style={{ maxWidth: 560 }}>
      <form onSubmit={submit}
            style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '20px 22px' }}>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: 14 }}>
          <div>
            <label style={label} htmlFor="date">Date</label>
            <input id="date" type="date" value={date} max={today()} onChange={(e) => setDate(e.target.value)} style={field} />
          </div>
          <div>
            <label style={label} htmlFor="amount">Amount (₹)</label>
            <input id="amount" type="number" min="0" step="0.01" inputMode="decimal" placeholder="0.00"
                   value={amount} onChange={(e) => setAmount(e.target.value)} style={field} />
          </div>
        </div>

        <div style={{ marginTop: 14 }}>
          <label style={label} htmlFor="description">Description</label>
          <input id="description" type="text" placeholder="e.g. uber ride to office"
                 value={description} onChange={(e) => setDescription(e.target.value)} style={field} />
        </div>

        {chips.length > 0 && (
          <div style={{ marginTop: 8, display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center' }}>
            <span style={{ fontSize: 11.5, color: MUTED }}>Suggested:</span>
            {chips.map((s) => (
              <button key={s.category} type="button" onClick={() => acceptChip(s)}
                      style={{ padding: '3px 9px', borderRadius: 999, border: '1px solid oklch(0.85 0.03 255)', background: 'oklch(0.97 0.012 255)', color: 'oklch(0.4 0.1 255)', fontSize: 12, fontWeight: 600, cursor: 'pointer' }}>
                {s.category}{s.subcategory ? ` · ${s.subcategory}` : ''}
              </button>
            ))}
          </div>
        )}

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: 14, marginTop: 14 }}>
          <div>
            <label style={label} htmlFor="category">Category{suggestedTag}</label>
            <select id="category" value={category} onChange={(e) => chooseCategoryManually(e.target.value)} style={field}>
              <option value="" disabled>choose…</option>
              {categories.map((c) => <option key={c} value={c}>{c}</option>)}
            </select>
          </div>
          <div>
            <label style={label} htmlFor="subcategory">Subcategory <span style={{ textTransform: 'none', fontWeight: 400 }}>(optional)</span></label>
            <div id="subcategory" style={{ paddingTop: 2 }}>
              {category
                ? <SubcategorySelect category={category} taxonomy={taxonomy} value={subcategory} onChange={setSubcategory} />
                : <span style={{ color: MUTED, fontSize: 13 }}>—</span>}
            </div>
          </div>
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: 14, marginTop: 14 }}>
          <div>
            <label style={label} htmlFor="txnType">Type</label>
            <select id="txnType" value={txnType} onChange={(e) => setTxnType(e.target.value)} style={field}>
              {TXN_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
            </select>
          </div>
          <div>
            <label style={label} htmlFor="merchant">Merchant <span style={{ textTransform: 'none', fontWeight: 400 }}>(optional)</span></label>
            <input id="merchant" type="text" placeholder="(none)" value={merchant} onChange={(e) => setMerchant(e.target.value)} style={field} />
          </div>
        </div>

        {txnType === 'expense' && setAsides.length > 0 && (
          <div style={{ marginTop: 14 }}>
            <label style={label} htmlFor="payFrom">Pay from</label>
            <select id="payFrom" value={payFrom} onChange={(e) => setPayFrom(e.target.value)} style={field}>
              <option value="">This month's money</option>
              {setAsides.map((a) => (
                <option key={a.id} value={String(a.id)}>{a.name} set-aside ({fmtINR(Number(a.balance))} in it)</option>
              ))}
            </select>
          </div>
        )}

        {splitBalanced && (
          <div style={{ marginTop: 14, border: '1px solid oklch(0.88 0.03 255)', background: 'oklch(0.98 0.012 255)', borderRadius: 9, padding: '10px 12px' }}>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontSize: 13, fontWeight: 600, color: 'oklch(0.35 0.06 255)' }}>
              <input type="checkbox" aria-label="Save as itemized split" checked={useSplit}
                     onChange={(e) => setUseSplit(e.target.checked)} />
              Save as itemized split ({splitItems.length} items)
            </label>
            <ul style={{ margin: '8px 0 0', padding: 0, listStyle: 'none', opacity: useSplit ? 1 : 0.5 }}>
              {splitItems.map((it, i) => (
                <li key={i} style={{ display: 'flex', justifyContent: 'space-between', gap: 10, padding: '2px 0', fontSize: 12.5, color: MUTED }}>
                  <span>{it.label}{it.subcategory ? <span style={{ marginLeft: 6, fontSize: 10.5, color: 'oklch(0.5 0.08 255)' }}>{it.subcategory}</span> : null}</span>
                  <span style={{ fontVariantNumeric: 'tabular-nums' }}>₹{Number(it.amount).toLocaleString('en-IN')}</span>
                </li>
              ))}
            </ul>
          </div>
        )}

        <div style={{ marginTop: 18, display: 'flex', alignItems: 'center', gap: 14 }}>
          <button type="submit" disabled={!valid || busy}
                  style={{ padding: '9px 18px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                           cursor: valid && !busy ? 'pointer' : 'default',
                           background: valid && !busy ? 'oklch(0.55 0.12 150)' : 'oklch(0.9 0.01 150)',
                           color: valid && !busy ? '#fff' : 'oklch(0.6 0.02 150)' }}>
            {busy ? 'Adding…' : 'Add transaction'}
          </button>
          {readOnly && <span style={{ fontSize: 13, color: MUTED }}>Demo is read-only — adding is disabled.</span>}
          {toast && <span style={{ fontSize: 13, fontWeight: 600, color: 'oklch(0.5 0.12 150)' }}>{toast}</span>}
          {error && <span style={{ fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</span>}
        </div>
      </form>
    </div>
  );
}
