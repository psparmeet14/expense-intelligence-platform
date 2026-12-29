import { useEffect, useState } from 'react';
import { getBudgets, saveBudgets } from '../api/budgets.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { useIsMobile } from '../lib/useIsMobile.js';
import PlanCard, { PlanRow } from './PlanCard.jsx';
import { AMBER, MUTED, card, field, mainButton, off, plainButton, small, tag } from '../lib/ui.js';

/** '' (blank input) = no budget; anything else must be a positive number. */
const parse = (v) => (v === '' ? null : Number(v));
const invalid = (v) => v !== '' && !(Number(v) > 0);
const asInput = (budget) => (budget == null ? '' : String(Number(budget)));

const COPY = {
  commitments: {
    title: 'Monthly commitments',
    intro: 'What leaves your salary every month: rent, home, investment, utilities and bills. Count the full amount, even when it goes out later in the month.',
    fillHint: 'Sets each commitment to your typical month, rounded up to the next ₹500. Review, then save.',
  },
  everyday: {
    title: 'Everyday budgets',
    intro: 'Limits for day-to-day spending, paid from your flexible money.',
    fillHint: 'Sets each spending budget you have to your typical month, rounded up to the next ₹500. Review, then save.',
  },
};

/**
 * Budget settings (Phase 10). One row per category with this month's budget; a change applies
 * from the current month onward (the server keeps past months' budgets). Only changed rows are
 * sent. `onSaved` lets the app refetch every budget-driven view.
 *
 * Phase 13.1: each row shows the category's typical month (from the server — the median of the
 * last 6 complete months), flags a spending budget set below it, and "Fill with my typical"
 * copies the server's suggestion (that figure rounded up to ₹500) into each existing spending
 * budget for review before Save.
 *
 * Phase 13.3: Plan shows two of these. `kind="commitments"` lists the five fixed categories (the
 * server's `commitment` flag) and saves with `commitments: true`; until commitments are set it
 * sends every row, so saving them as they are counts too, and Fill also fills an empty box.
 * `kind="everyday"` lists the rest.
 *
 * Phase 14: the values show first, with their total from the server, and Edit opens the form in place;
 * Cancel leaves everything as it was. What isn't set yet opens as the form.
 */
export default function Budgets({ kind = 'everyday', readOnly = false, onSaved }) {
  const commitments = kind === 'commitments';
  const copy = COPY[commitments ? 'commitments' : 'everyday'];
  const isMobile = useIsMobile();
  const [data, setData] = useState(null);
  const [draft, setDraft] = useState({});
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [error, setError] = useState(null);
  const [editing, setEditing] = useState(false);
  const [back, setBack] = useState(false);          // the form was open just before

  function load(settings) {
    setData(settings);
    setDraft(Object.fromEntries(settings.items.map((i) => [i.category, asInput(i.budget)])));
  }

  useEffect(() => {
    getBudgets().then(load).catch((e) => setError(e.message));
  }, []);

  if (!data) {
    return <div style={{ ...card, color: error ? 'var(--over)' : MUTED }}>{error || 'Loading budgets…'}</div>;
  }

  const items = data.items.filter((i) => Boolean(i.commitment) === commitments);
  const confirming = commitments && !data.commitmentsSet;   // the first save sets them, changed or not
  const unset = commitments ? confirming : items.every((i) => i.budget == null);
  const belowTypical = (item, budget) => item.goalType === 'cap' && budget != null && Number(item.typical) > 0 && budget < Number(item.typical);

  if (readOnly || (!unset && !editing)) {
    return (
      <PlanCard title={copy.title} msg={msg} back={back} onEdit={readOnly ? undefined : () => { setMsg(null); setEditing(true); }}>
        {items.map((item) => {
          const budget = item.budget == null ? null : Number(item.budget);
          return (
            <PlanRow key={item.category} name={item.category} value={budget == null ? null : fmtINR(budget)}
                     note={belowTypical(item, budget) && <span style={{ color: AMBER }}>below your typical month, {fmtINR(Number(item.typical))}</span>} />
          );
        })}
        <PlanRow total name="Total" value={fmtINR(Number(commitments ? data.commitmentsTotal : data.everydayTotal))} />
      </PlanCard>
    );
  }

  function close() {
    setEditing(false);
    setBack(true);
    setError(null);
  }

  // The server's suggestion (typical month rounded up to ₹500). An empty everyday box is a choice,
  // so Fill leaves it; a commitment is filled even when empty.
  const fillable = items.filter((i) => i.suggested != null && (commitments || i.budget != null));
  function fillWithTypical() {
    setDraft({ ...draft, ...Object.fromEntries(fillable.map((i) => [i.category, asInput(i.suggested)])) });
  }
  const changed = items.filter((i) => draft[i.category] !== asInput(i.budget));
  const anyInvalid = items.some((i) => invalid(draft[i.category]));
  const toSend = confirming ? items : changed;
  const canSave = !busy && toSend.length > 0 && !anyInvalid;

  async function save(e) {
    e.preventDefault();
    if (!canSave) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      load(await saveBudgets(toSend.map((i) => ({ category: i.category, budget: parse(draft[i.category]) })), commitments));
      setMsg(`Saved — applies from ${monthLabel(data.month)}.`);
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
      <h2 style={{ margin: '0 0 4px', fontSize: 18, fontWeight: 700 }}>{copy.title}</h2>
      <div style={{ fontSize: 13, color: MUTED, marginBottom: 14 }}>
        {copy.intro} Changes apply from <strong>{monthLabel(data.month)}</strong> onward — earlier months
        keep what they had. Leave a box empty for none.
      </div>
      {confirming && (
        <div style={{ fontSize: 13, fontWeight: 600, color: AMBER, marginBottom: 12 }}>
          Check these and save, even if they're right, to see what's safe to spend each day.
        </div>
      )}
      {fillable.length > 0 && (
        <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap', marginBottom: 12 }}>
          <button type="button" onClick={fillWithTypical}
                  style={{ ...plainButton, ...small }}>
            Fill with my typical
          </button>
          <span style={{ fontSize: 13, color: MUTED }}>{copy.fillHint}</span>
        </div>
      )}

      <div style={{ display: 'flex', flexDirection: 'column' }}>
        {items.map((item) => {
          const value = draft[item.category];
          const isChanged = value !== asInput(item.budget);
          const bad = invalid(value);
          const typical = item.typical == null ? null : Number(item.typical);
          return (
            <div key={item.category}
                 style={{ display: 'grid', alignItems: 'center', gap: isMobile ? 6 : 16, padding: '10px 0',
                          gridTemplateColumns: isMobile ? '1fr' : 'minmax(160px, 1.1fr) minmax(140px, 1fr) 1.4fr',
                          borderTop: '1px solid var(--line)' }}>
              <label htmlFor={`budget-${item.category}`} style={{ fontSize: 14, fontWeight: 600, display: 'flex', alignItems: 'center', gap: 8 }}>
                {item.category}
                {item.goalType === 'target' && (
                  <span style={tag('picked')}>target</span>
                )}
                {isChanged && <span title="changed" style={{ width: 7, height: 7, borderRadius: 99, background: 'var(--heading)' }} />}
              </label>
              <div style={{ position: 'relative' }}>
                <span style={{ position: 'absolute', left: 10, top: 0, bottom: 0, display: 'flex', alignItems: 'center', fontSize: 14, color: MUTED }}>₹</span>
                <input id={`budget-${item.category}`} type="number" min="1" step="any" inputMode="decimal"
                       placeholder="no budget" value={value}
                       onChange={(e) => setDraft({ ...draft, [item.category]: e.target.value })}
                       style={{ ...field, paddingLeft: 24, border: bad ? '1px solid var(--over)' : field.border }} />
              </div>
              <div style={{ fontSize: 13, color: bad ? 'var(--over)' : MUTED }}>
                {bad ? 'Must be more than ₹0 — or leave empty for no budget.' : (
                  <>
                    {typical != null && <>Typical month {fmtINR(typical)}</>}
                    {!bad && belowTypical(item, parse(value)) && <span style={{ color: AMBER, fontWeight: 600 }}> · below your typical month</span>}
                    {typical != null && item.since && ' · '}
                    {item.since && <>since {monthLabel(item.since)}</>}
                    {item.goalType === 'target' && <> · invest at least this much</>}
                  </>
                )}
              </div>
            </div>
          );
        })}
      </div>

      <div style={{ marginTop: 14, display: 'flex', gap: 12, alignItems: 'center', flexWrap: 'wrap' }}>
        <button type="submit" disabled={!canSave}
                style={{ ...mainButton, ...(canSave || busy ? null : off) }}>
          {busy ? 'Saving…' : confirming ? 'Save commitments' : changed.length > 1 ? `Save ${changed.length} changes` : 'Save'}
        </button>
        {!busy && (unset ? changed.length > 0 && <button type="button" onClick={() => load(data)} style={plainButton}>Reset</button>
          : <button type="button" onClick={() => { load(data); close(); }} style={plainButton}>Cancel</button>)}
        {error && <span role="alert" style={{ fontSize: 13, color: 'var(--over)' }}>{error}</span>}
      </div>
    </form>
  );
}
