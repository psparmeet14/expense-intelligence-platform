import { useEffect, useState } from 'react';
import { getBudgets, saveBudgets } from '../api/budgets.js';
import { fmtINR, monthLabel } from '../lib/format.js';
import { useIsMobile } from '../lib/useIsMobile.js';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' };
const field = { width: '100%', padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };

/** '' (blank input) = no budget; anything else must be a positive number. */
const parse = (v) => (v === '' ? null : Number(v));
const invalid = (v) => v !== '' && !(Number(v) > 0);
const asInput = (budget) => (budget == null ? '' : String(Number(budget)));
const AMBER = 'oklch(0.5 0.12 75)';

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

  function load(settings) {
    setData(settings);
    setDraft(Object.fromEntries(settings.items.map((i) => [i.category, asInput(i.budget)])));
  }

  useEffect(() => {
    getBudgets().then(load).catch((e) => setError(e.message));
  }, []);

  if (!data) {
    return <div style={{ ...card, color: error ? 'oklch(0.5 0.15 25)' : MUTED }}>{error || 'Loading budgets…'}</div>;
  }

  const items = data.items.filter((i) => Boolean(i.commitment) === commitments);
  // The server's suggestion (typical month rounded up to ₹500). An empty everyday box is a choice,
  // so Fill leaves it; a commitment is filled even when empty.
  const fillable = items.filter((i) => i.suggested != null && (commitments || i.budget != null));
  function fillWithTypical() {
    setDraft({ ...draft, ...Object.fromEntries(fillable.map((i) => [i.category, asInput(i.suggested)])) });
  }
  const changed = items.filter((i) => draft[i.category] !== asInput(i.budget));
  const anyInvalid = items.some((i) => invalid(draft[i.category]));
  const confirming = commitments && !data.commitmentsSet;   // the first save sets them, changed or not
  const toSend = confirming ? items : changed;
  const canSave = !readOnly && !busy && toSend.length > 0 && !anyInvalid;

  async function save(e) {
    e.preventDefault();
    if (!canSave) return;
    setBusy(true); setError(null); setMsg(null);
    try {
      load(await saveBudgets(toSend.map((i) => ({ category: i.category, budget: parse(draft[i.category]) })), commitments));
      setMsg(`Saved — applies from ${monthLabel(data.month)}.`);
      onSaved?.();
      setTimeout(() => setMsg(null), 3000);
    } catch (err) {
      setError(err.status === 403 ? 'Read-only demo — sign in as owner to change budgets.' : err.message);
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
      {!readOnly && fillable.length > 0 && (
        <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap', marginBottom: 12 }}>
          <button type="button" onClick={fillWithTypical}
                  style={{ padding: '7px 13px', borderRadius: 9, fontSize: 13, fontWeight: 600, cursor: 'pointer',
                           border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)' }}>
            Fill with my typical
          </button>
          <span style={{ fontSize: 12.5, color: MUTED }}>{copy.fillHint}</span>
        </div>
      )}

      <div style={{ display: 'flex', flexDirection: 'column' }}>
        {items.map((item) => {
          const value = draft[item.category];
          const isChanged = value !== asInput(item.budget);
          const bad = invalid(value);
          const typical = item.typical == null ? null : Number(item.typical);
          const belowTypical = item.goalType === 'cap' && !bad && value !== '' && typical > 0 && Number(value) < typical;
          return (
            <div key={item.category}
                 style={{ display: 'grid', alignItems: 'center', gap: isMobile ? 6 : 16, padding: '10px 0',
                          gridTemplateColumns: isMobile ? '1fr' : 'minmax(160px, 1.1fr) minmax(140px, 1fr) 1.4fr',
                          borderTop: '1px solid oklch(0.95 0.004 260)' }}>
              <label htmlFor={`budget-${item.category}`} style={{ fontSize: 14, fontWeight: 600, display: 'flex', alignItems: 'center', gap: 8 }}>
                {item.category}
                {item.goalType === 'target' && (
                  <span style={{ fontSize: 11, fontWeight: 600, padding: '2px 7px', borderRadius: 999,
                                 background: 'oklch(0.95 0.03 255)', color: 'oklch(0.45 0.08 255)' }}>target</span>
                )}
                {isChanged && <span title="changed" style={{ width: 7, height: 7, borderRadius: 99, background: 'oklch(0.6 0.13 75)' }} />}
              </label>
              <div style={{ position: 'relative' }}>
                <span style={{ position: 'absolute', left: 10, top: 8, fontSize: 14, color: MUTED }}>₹</span>
                <input id={`budget-${item.category}`} type="number" min="1" step="any" inputMode="decimal"
                       placeholder="no budget" value={value} disabled={readOnly}
                       onChange={(e) => setDraft({ ...draft, [item.category]: e.target.value })}
                       style={{ ...field, paddingLeft: 24, border: bad ? '1px solid oklch(0.6 0.15 25)' : field.border }} />
              </div>
              <div style={{ fontSize: 12.5, color: bad ? 'oklch(0.5 0.15 25)' : MUTED }}>
                {bad ? 'Must be more than ₹0 — or leave empty for no budget.' : (
                  <>
                    {typical != null && <>Typical month {fmtINR(typical)}</>}
                    {belowTypical && <span style={{ color: AMBER, fontWeight: 600 }}> · below your typical month</span>}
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
                style={{ padding: '9px 18px', borderRadius: 9, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: canSave ? 'pointer' : 'default',
                         background: canSave || busy ? 'oklch(0.55 0.12 150)' : 'oklch(0.9 0.01 150)',
                         color: canSave || busy ? '#fff' : 'oklch(0.6 0.02 150)' }}>
          {busy ? 'Saving…' : confirming ? 'Save commitments' : changed.length > 1 ? `Save ${changed.length} changes` : 'Save'}
        </button>
        {changed.length > 0 && !busy && (
          <button type="button" onClick={() => load(data)}
                  style={{ padding: '9px 14px', borderRadius: 9, fontSize: 14, fontWeight: 600, cursor: 'pointer',
                           border: '1px solid oklch(0.88 0.006 260)', background: '#fff', color: 'oklch(0.35 0.015 260)' }}>
            Reset
          </button>
        )}
        {readOnly && <span style={{ fontSize: 13, color: MUTED }}>Demo is read-only.</span>}
        {msg && <span style={{ fontSize: 13, fontWeight: 600, color: 'oklch(0.5 0.12 150)' }}>{msg}</span>}
        {error && <span role="alert" style={{ fontSize: 13, color: 'oklch(0.5 0.15 25)' }}>{error}</span>}
      </div>
    </form>
  );
}
