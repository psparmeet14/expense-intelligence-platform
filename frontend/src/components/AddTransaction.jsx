import { useEffect, useRef, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { changeEntry, createTransaction, deleteEntry, newEntryId, suggestCategory } from '../api/entry.js';
import { suggestSplit } from '../api/split.js';
import PayFromSelect, { paySources } from './PayFromSelect.jsx';
import SubcategorySelect from './SubcategorySelect.jsx';
import Usuals from './Usuals.jsx';
import { fmtMoney, localDay } from '../lib/format.js';
import { isHome } from '../lib/home.js';
import { CATEGORIES, useKept } from '../lib/kept.js';
import { keepWaiting } from '../lib/outbox.js';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.15 25)';
const TXN_TYPES = ['expense', 'income', 'investment', 'transfer'];
const SUGGEST_TIMEOUT_MS = 800;   // spec §3 budget; then degrade to manual
const SUGGEST_DEBOUNCE_MS = 600;
const SPLIT_TIMEOUT_MS = 4000;    // item extraction (structured output) is a bigger call than a category suggest

const label = { display: 'block', fontSize: 12.5, fontWeight: 600, color: MUTED, marginBottom: 5 };
// 16 px: iOS zooms the page into any smaller field.
const field = { width: '100%', padding: '9px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 16, boxSizing: 'border-box', background: '#fff', fontFamily: 'inherit', color: 'inherit' };
const quietBtn = { padding: '10px 16px', borderRadius: 9, border: '1px solid oklch(0.88 0.006 260)', background: '#fff', fontSize: 14, fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit', color: 'oklch(0.35 0.015 260)' };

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
 * The entry form (Phase 13.4): your usuals, amount, what, category and day; the rest under More.
 * The category fills itself in when it can (what the same words were last time, then your rules,
 * then the AI), and stays yours to change. The server re-validates everything.
 *
 * Without `entry` it adds: `onCreated(saved, another)` gets `{ id, version, what }`, and Add another
 * clears the form but keeps the day. With an `entry` made in the app it changes that entry, or
 * deletes it after asking once: `onChanged(text)`. `note` shows under the buttons. A change that
 * would cost the entry its split says so first.
 *
 * Phase 13.3: an expense can be paid from a set-aside ("Pay from", shown once one exists). It
 * draws that balance down instead of this month's money; what the balance can't cover is
 * everyday spending, which the server works out.
 *
 * Part B: in the home build an expense the Mac didn't answer for, or wants a sign-in for, is kept on
 * this device, and `onCreated` gets `{ waiting: true, what }`. `alone` says that's known already, so
 * it's kept at once instead of after five seconds. What the server refuses is shown here as before.
 */
export default function AddTransaction({ entry = null, mobile = false, alone = false, onCreated, onChanged, note = null }) {
  const taxonomy = useKept(CATEGORIES);
  const categories = taxonomy ? Object.keys(taxonomy) : [];
  const setAsides = useApi('/api/set-asides').data?.items ?? [];

  const [date, setDate] = useState(entry?.date ?? localDay());
  const [otherDay, setOtherDay] = useState(entry != null && entry.date !== localDay() && entry.date !== localDay(1));
  const [amount, setAmount] = useState(entry ? String(Number(entry.amount)) : '');
  const [description, setDescription] = useState(entry?.description ?? '');
  const [txnType, setTxnType] = useState(entry?.txnType ?? 'expense');
  const [category, setCategory] = useState(entry?.category ?? '');
  const [subcategory, setSubcategory] = useState(entry?.subcategory ?? null);
  const [merchant, setMerchant] = useState(entry?.merchant ?? '');
  const [payFrom, setPayFrom] = useState(entry?.setAsideId == null ? '' : String(entry.setAsideId));   // a set-aside id, or '' for this month
  const [acceptedSource, setAcceptedSource] = useState(null);  // origin of an accepted suggestion: 'RULE' | 'LLM' | null (manual)
  const [chips, setChips] = useState([]);                  // ranked options when not pre-selected
  const [usual, setUsual] = useState(null);                // the usual that filled the form, while it's untouched
  const [splitItems, setSplitItems] = useState(entry?.items?.length ? entry.items : null);   // proposed or saved line items
  const [useSplit, setUseSplit] = useState(true);          // the one-tap toggle (on by default)
  const [splitting, setSplitting] = useState(false);       // waiting to hear whether there's a split to offer
  const [more, setMore] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [asking, setAsking] = useState(false);             // "Delete this entry?"
  const idRef = useRef(newEntryId());                      // this entry's own id: a retry can't add it twice
  const amountRef = useRef(null);

  // refs so the async suggest callback reads the latest values without re-subscribing
  const srcRef = useRef(acceptedSource); srcRef.current = acceptedSource;
  const catRef = useRef(category); catRef.current = category;
  // The description whose category is already settled: the entry's own, or a usual's.
  const settledRef = useRef(entry?.description ?? null);

  // On a phone the keypad would cover the usuals, so it waits for a tap on Amount.
  useEffect(() => { if (!mobile && !entry) amountRef.current?.focus(); }, [mobile, entry]);

  // Debounced live suggest on the description; 800ms budget, then degrade.
  useEffect(() => {
    const desc = description.trim();
    setChips([]);
    if (desc.length < 3 || desc === settledRef.current) return undefined;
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
            setChips((r.suggestions || []).filter((s) => s.category !== catRef.current).map((s) => ({ ...s, source: r.source })));
          }
        })
        .catch(() => setChips([]));   // timeout/failure → stay manual, never error
    }, SUGGEST_DEBOUNCE_MS);
    return () => { clearTimeout(debounce); ctrl.abort(); };
  }, [description]);

  // Phase 5 fast-follow: propose a line-item split when the description is multi-item and a
  // category is known (needed for subcategory context). Depends on description + category only —
  // the extractor never sees the amount; the balance is checked client-side below. An entry being
  // changed keeps the split it has while neither has changed.
  const sameWords = entry != null && description.trim() === (entry.description ?? '') && category === entry.category;
  useEffect(() => {
    const desc = description.trim();
    setSplitting(false);
    if (sameWords) {
      setSplitItems(entry.items?.length ? entry.items : null);
      return undefined;
    }
    setSplitItems(null);
    if (!looksMultiItem(desc) || !category) return undefined;
    setSplitting(true);
    let current = true;
    const ctrl = new AbortController();
    const debounce = setTimeout(() => {
      const timeout = setTimeout(() => ctrl.abort(), SPLIT_TIMEOUT_MS);
      suggestSplit(desc, category, ctrl.signal)
        .then((r) => {
          clearTimeout(timeout);
          setSplitItems(r.items && r.items.length >= 2 ? r.items : null);
          setUseSplit(true);
        })
        .catch(() => setSplitItems(null))    // failure/timeout → no proposal, never error
        .finally(() => { if (current) setSplitting(false); });
    }, SUGGEST_DEBOUNCE_MS);
    return () => { current = false; clearTimeout(debounce); ctrl.abort(); };
  }, [description, category, sameWords, entry]);

  function pickUsual(u) {
    settledRef.current = u.label.trim();
    setUsual(u);
    setAmount(String(Number(u.amount)));
    setDescription(u.label);
    setTxnType('expense');
    setCategory(u.category);
    setSubcategory(u.subcategory ?? null);
    setAcceptedSource('RULE');   // your own earlier choice, like "same as last time"
    setMerchant(''); setPayFrom(''); setError(null);
  }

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

  function clearForAnother() {   // everything but the day
    idRef.current = newEntryId();
    settledRef.current = null;
    setUsual(null); setAmount(''); setDescription(''); setTxnType('expense'); setCategory(''); setSubcategory(null);
    setMerchant(''); setAcceptedSource(null); setChips([]); setSplitItems(null); setUseSplit(true); setPayFrom('');
    if (!mobile) amountRef.current?.focus();
  }

  const valid = Number(amount) > 0 && category !== '' && date !== '' && date <= localDay();

  // The one-tap offer appears only when the proposed items already sum to the amount exactly
  // (integer paise). If they don't, we simply don't offer — the row saves plain, no friction.
  const splitBalanced = splitItems != null && splitItems.length >= 2 && Number(amount) > 0
    && paise(amount) === splitItems.reduce((s, i) => s + paise(i.amount), 0);
  const willSplit = useSplit && splitBalanced;
  const wasSplit = sameWords && entry.items?.length > 0;
  // Its split no longer matches, and there's no other to put in its place: never let it go quietly.
  // (Unticked is the owner's own choice, and the box still shows it.)
  const losesSplit = entry?.items?.length > 0 && !splitBalanced;
  const checkingSplit = losesSplit && splitting;

  const sources = paySources(setAsides, entry);
  const fromSetAside = txnType === 'expense' && payFrom !== '' ? sources.find((a) => String(a.id) === payFrom) : null;

  /** The split to send: undefined leaves it to the server (none, or as it was), [] removes it. */
  function splitToSend() {
    if (willSplit) {
      return wasSplit && splitItems === entry.items ? undefined
        : splitItems.map((i) => ({ label: i.label, amount: i.amount, subcategory: i.subcategory ?? null }));
    }
    return wasSplit && splitBalanced ? [] : undefined;
  }

  /** On the Mac, or kept here until it can be reached. */
  async function add(body, what) {
    if (!alone) {
      try {
        const saved = await createTransaction(body);
        return { id: saved.id, version: saved.version, what };
      } catch (err) {
        if (!isHome() || !(err.unreachable || err.status === 401)) throw err;
      }
    }
    try {
      keepWaiting(body, what);
    } catch {
      throw new Error("This can't be sent now, and there's no room to keep it here. It isn't saved yet.");
    }
    return { waiting: true, what };
  }

  async function save(another) {
    if (!valid || busy || checkingSplit) return;
    setBusy(true);
    setError(null);
    const body = {
      date,
      amount: Number(amount),
      txnType,
      category,
      subcategory: subcategory || null,
      merchant: merchant.trim() || null,
      description: description.trim() || null,
      suggestionSource: acceptedSource,   // 'RULE' | 'LLM' | null (manual → HUMAN)
      items: splitToSend(),               // Phase 5 fast-follow; the server re-checks the sum
      setAsideId: fromSetAside ? fromSetAside.id : null,
    };
    const what = `${fmtMoney(body.amount)} · ${category}${willSplit ? ` · ${splitItems.length} items` : ''}`
      + (fromSetAside ? ` · from ${fromSetAside.name}` : '');
    try {
      if (entry) {
        await changeEntry(entry.id, { ...body, version: entry.version });
        onChanged?.(`Saved ${what}`);
      } else {
        const added = await add({ ...body, id: idRef.current }, what);
        if (another) clearForAnother();
        onCreated?.(added, another);
      }
    } catch (err) {
      // 403 = the demo role hit the server-side write gate (the disabled UI is advisory only).
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to add transactions.' : err.message);
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    setBusy(true);
    setError(null);
    try {
      await deleteEntry(entry.id, entry.version);
      onChanged?.(`Deleted ${fmtMoney(entry.amount)} · ${entry.category}`);
    } catch (err) {
      setAsking(false);
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  const suggestedTag = acceptedSource && category
    ? <span style={{ marginLeft: 6, fontWeight: 600, color: 'oklch(0.5 0.13 255)' }}>· filled in for you</span>
    : null;
  const day = otherDay ? 'other' : date === localDay() ? 'today' : date === localDay(1) ? 'yesterday' : 'other';
  const dayBtn = (on) => ({ ...quietBtn, flex: '1 1 0', padding: '9px 6px', whiteSpace: 'nowrap',
                            ...(on ? { border: '1px solid oklch(0.45 0.08 255)', background: 'oklch(0.95 0.025 255)', color: 'oklch(0.35 0.09 255)' } : {}) });
  // What's set under More, so a value filled in for you is never out of sight.
  const underMore = [subcategory, txnType !== 'expense' && txnType, merchant.trim(), fromSetAside && `from ${fromSetAside.name}`].filter(Boolean);
  const primary = valid && !busy && !checkingSplit;

  return (
    <form onSubmit={(e) => { e.preventDefault(); save(false); }}>
      {!entry && <Usuals chosen={usual} onPick={pickUsual} />}

      <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0,2fr) minmax(0,3fr)', gap: 12 }}>
        <div>
          <label style={label} htmlFor="amount">Amount</label>
          <input id="amount" ref={amountRef} type="number" min="0" step="0.01" inputMode="decimal" placeholder="₹"
                 value={amount} onChange={(e) => { setAmount(e.target.value); setUsual(null); }} style={{ ...field, fontWeight: 600 }} />
        </div>
        <div>
          <label style={label} htmlFor="description">What</label>
          <input id="description" type="text" placeholder="e.g. cab to office" autoComplete="off"
                 value={description} onChange={(e) => { setDescription(e.target.value); setUsual(null); }} style={field} />
        </div>
      </div>

      <div style={{ marginTop: 12 }}>
        <label style={label} htmlFor="category">Category{suggestedTag}</label>
        <select id="category" value={category} onChange={(e) => chooseCategoryManually(e.target.value)} style={field}>
          <option value="" disabled>choose…</option>
          {categories.map((c) => <option key={c} value={c}>{c}</option>)}
        </select>
      </div>

      {chips.length > 0 && (
        <div style={{ marginTop: 8, display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center' }}>
          <span style={{ fontSize: 12, color: MUTED }}>Maybe:</span>
          {chips.map((s) => (
            <button key={s.category} type="button" onClick={() => acceptChip(s)}
                    style={{ padding: '6px 11px', borderRadius: 999, border: '1px solid oklch(0.85 0.03 255)', background: 'oklch(0.97 0.012 255)', color: 'oklch(0.4 0.1 255)', fontSize: 12.5, fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit' }}>
              {s.category}{s.subcategory ? ` · ${s.subcategory}` : ''}
            </button>
          ))}
        </div>
      )}

      <div role="group" aria-label="Day" style={{ marginTop: 12 }}>
        <span style={label}>Day</span>
        <div style={{ display: 'flex', gap: 8 }}>
          <button type="button" aria-pressed={day === 'today'} style={dayBtn(day === 'today')}
                  onClick={() => { setDate(localDay()); setOtherDay(false); }}>Today</button>
          <button type="button" aria-pressed={day === 'yesterday'} style={dayBtn(day === 'yesterday')}
                  onClick={() => { setDate(localDay(1)); setOtherDay(false); }}>Yesterday</button>
          <button type="button" aria-pressed={day === 'other'} style={dayBtn(day === 'other')}
                  onClick={() => setOtherDay(true)}>Another day</button>
        </div>
        {day === 'other' && (
          <input id="date" aria-label="Date" type="date" value={date} max={localDay()}
                 onChange={(e) => { setDate(e.target.value); setOtherDay(true); }} style={{ ...field, marginTop: 8 }} />
        )}
      </div>

      <button type="button" aria-expanded={more} onClick={() => setMore((m) => !m)}
              style={{ marginTop: 12, padding: '4px 0', border: 'none', background: 'none', cursor: 'pointer', fontFamily: 'inherit',
                       fontSize: 13.5, fontWeight: 600, color: 'oklch(0.45 0.08 255)', textAlign: 'left', maxWidth: '100%' }}>
        {more ? 'Less ▴' : 'More ▾'}
        {!more && underMore.length > 0 && <span style={{ marginLeft: 8, fontWeight: 500, color: MUTED }}>{underMore.join(' · ')}</span>}
      </button>
      {more && (
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, minmax(0,1fr))', gap: 12, marginTop: 6 }}>
          <div>
            <span style={label}>Subcategory</span>
            {category
              ? <SubcategorySelect category={category} taxonomy={taxonomy} value={subcategory} onChange={setSubcategory} style={field} />
              : <span style={{ color: MUTED, fontSize: 13 }}>Pick a category first</span>}
          </div>
          <div>
            <label style={label} htmlFor="txnType">Type</label>
            <select id="txnType" value={txnType} onChange={(e) => setTxnType(e.target.value)} style={field}>
              {TXN_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
            </select>
          </div>
          <div style={{ gridColumn: '1 / -1' }}>
            <label style={label} htmlFor="merchant">Merchant</label>
            <input id="merchant" type="text" value={merchant} onChange={(e) => setMerchant(e.target.value)} style={field} />
          </div>
          {txnType === 'expense' && sources.length > 0 && (
            <div style={{ gridColumn: '1 / -1' }}>
              <label style={label} htmlFor="payFrom">Pay from</label>
              <PayFromSelect sources={sources} value={payFrom} onChange={setPayFrom} style={field} />
            </div>
          )}
        </div>
      )}

      {splitBalanced && (
        <div style={{ marginTop: 14, border: '1px solid oklch(0.88 0.03 255)', background: 'oklch(0.98 0.012 255)', borderRadius: 9, padding: '10px 12px' }}>
          <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontSize: 13.5, fontWeight: 600, color: 'oklch(0.35 0.06 255)' }}>
            <input type="checkbox" checked={useSplit} onChange={(e) => setUseSplit(e.target.checked)} />
            Split into {splitItems.length} items
          </label>
          <ul style={{ margin: '8px 0 0', padding: 0, listStyle: 'none', opacity: useSplit ? 1 : 0.5 }}>
            {splitItems.map((it, i) => (
              <li key={i} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 10, padding: '3px 0', fontSize: 13, color: MUTED }}>
                <span style={{ minWidth: 0, overflowWrap: 'anywhere' }}>{it.label}
                  {!entry && it.subcategory ? <span style={{ marginLeft: 6, fontSize: 11, color: 'oklch(0.5 0.08 255)' }}>{it.subcategory}</span> : null}</span>
                <span style={{ display: 'flex', alignItems: 'center', gap: 8, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>
                  {entry && useSplit && (
                    <SubcategorySelect category={category} taxonomy={taxonomy} value={it.subcategory} name={`Subcategory of ${it.label}`}
                                       onChange={(v) => setSplitItems(splitItems.map((x, n) => (n === i ? { ...x, subcategory: v } : x)))} />
                  )}
                  {fmtMoney(it.amount)}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}

      {losesSplit && (
        <div role="status" style={{ marginTop: 14, fontSize: 13.5, color: 'oklch(0.35 0.015 260)' }}>
          {checkingSplit ? 'Checking its split…' : `Saving will remove its split into ${entry.items.length} items.`}
        </div>
      )}

      {asking ? (
        <div role="alertdialog" aria-label="Delete this entry?" style={{ marginTop: 16 }}>
          <div style={{ fontSize: 14, marginBottom: 10 }}><strong>Delete this entry?</strong> This can't be undone.</div>
          <div style={{ display: 'flex', gap: 10 }}>
            <button type="button" onClick={remove} disabled={busy}
                    style={{ ...quietBtn, border: 'none', background: RED, color: '#fff' }}>{busy ? 'Deleting…' : 'Delete it'}</button>
            <button type="button" onClick={() => setAsking(false)} style={quietBtn}>Keep it</button>
          </div>
        </div>
      ) : (
        <div style={{ marginTop: 16, display: 'flex', alignItems: 'center', gap: 10 }}>
          <button type="submit" disabled={!primary}
                  style={{ ...quietBtn, border: 'none', padding: '10px 26px', cursor: primary ? 'pointer' : 'default',
                           background: primary ? 'oklch(0.55 0.12 150)' : 'oklch(0.9 0.01 150)',
                           color: primary ? '#fff' : 'oklch(0.6 0.02 150)' }}>
            {entry ? 'Save' : busy ? 'Adding…' : 'Add'}
          </button>
          {entry
            ? <button type="button" onClick={() => setAsking(true)} style={{ ...quietBtn, marginLeft: 'auto', color: RED }}>Delete</button>
            : (
              <button type="button" onClick={() => save(true)} disabled={!primary}
                      style={{ ...quietBtn, cursor: primary ? 'pointer' : 'default', color: primary ? quietBtn.color : 'oklch(0.65 0.01 260)' }}>
                Add another
              </button>
            )}
        </div>
      )}
      {error && <div role="alert" style={{ marginTop: 10, fontSize: 13.5, color: RED }}>{error}</div>}
      {note && <div style={{ marginTop: 12 }}>{note}</div>}
    </form>
  );
}
