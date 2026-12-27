import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { acceptSuggestions, chooseForAll } from '../api/review.js';
import { capitalize, fmtDayMonth, fmtMoney } from '../lib/format.js';
import SubcategorySelect from './SubcategorySelect.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.15 25)';
const GREEN = 'oklch(0.5 0.12 150)';
const LINE = '1px solid oklch(0.94 0.004 260)';
const quiet = { padding: '9px 14px', borderRadius: 9, border: '1px solid oklch(0.88 0.006 260)', background: '#fff',
                fontFamily: 'inherit', fontSize: 14, fontWeight: 600, color: 'oklch(0.35 0.015 260)', cursor: 'pointer' };
const strong = { ...quiet, border: `1px solid ${GREEN}`, background: GREEN, color: '#fff' };
const select = { padding: '7px 9px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', background: '#fff',
                 fontFamily: 'inherit', fontSize: 16, color: 'inherit', maxWidth: '100%' };   // 16px: an iPhone zooms in on anything smaller

const keyOf = (g) => `${g.category}|${g.subcategory ?? ''}`;
const entriesOf = (g) => g.names.flatMap((n) => n.entries);
const count = (n, one, many) => `${n} ${n === 1 ? one : many}`;

function titleOf(g) {
  if (g.subcategory) return `${g.category} → ${g.subcategory}`;
  return g.needsChoice ? `${g.category} → no suggestion yet` : g.category;
}

/** "Saved 13 entries. 1 had changed meanwhile and was left as it is." */
function outcome({ saved, left }) {
  return [saved > 0 && `Saved ${count(saved, 'entry', 'entries')}.`,
          left > 0 && `${left} had changed meanwhile and ${left === 1 ? 'was left as it is' : 'were left as they are'}.`]
    .filter(Boolean).join(' ');
}

/**
 * What waits for review, grouped by the suggested subcategory (Phase 13.4 part C). A group is
 * accepted in one tap; opened, each name in it can get another subcategory, saved as it's picked.
 * `onSaved(text)` tells the page to read everything again, so what's done leaves the list.
 */
export default function ReviewQueue({ groups, loading = false, readOnly = false, onSaved }) {
  const taxonomy = useApi('/api/taxonomy').data;
  const [open, setOpen] = useState(null);
  const [asking, setAsking] = useState(false);       // "Accept 41 suggestions?"
  const [saving, setSaving] = useState(false);
  const [failed, setFailed] = useState(null);        // { at, text }: said where it was tapped
  const [places] = useState(() => new Map());        // groups shrink as you go, but don't move under your finger
  groups.forEach((g) => { if (!places.has(keyOf(g))) places.set(keyOf(g), places.size); });

  const shown = [...groups].sort((a, b) => places.get(keyOf(a)) - places.get(keyOf(b)));
  const suggested = groups.filter((g) => !g.needsChoice).flatMap(entriesOf);
  const busy = saving || loading;

  async function save(at, write) {
    setSaving(true);
    setFailed(null);
    try {
      const result = await write();
      setAsking(false);
      onSaved?.(outcome(result));
    } catch (err) {
      setFailed({ at, text: err.message });
    } finally {
      setSaving(false);
    }
  }
  const problem = (at) => failed?.at === at && <div role="alert" style={{ marginTop: 8, fontSize: 13.5, color: RED }}>{failed.text}</div>;

  return (
    <div style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '14px 18px 4px' }}>
      <div style={{ fontSize: 13.5, color: MUTED, lineHeight: 1.45, marginBottom: 12 }}>
        The AI wasn't sure of these subcategories. No budget depends on them.
      </div>
      {!readOnly && suggested.length > 0 && (
        <div style={{ marginBottom: 14 }}>
          {asking ? (
            <div role="alertdialog" aria-label="Accept all suggestions?">
              <div style={{ fontSize: 14, marginBottom: 10 }}>
                <strong>Accept {count(suggested.length, 'suggestion', 'suggestions')}?</strong> You can still change any of them in Activity.
              </div>
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <button type="button" disabled={busy} style={strong} onClick={() => save('all', () => acceptSuggestions(suggested))}>
                  {saving ? 'Saving…' : 'Accept them'}
                </button>
                <button type="button" disabled={busy} style={quiet} onClick={() => setAsking(false)}>Cancel</button>
              </div>
            </div>
          ) : (
            <button type="button" disabled={busy} style={quiet} onClick={() => setAsking(true)}>Accept all suggestions</button>
          )}
          {problem('all')}
        </div>
      )}

      {shown.map((g) => {
        const key = keyOf(g);
        const isOpen = open === key;
        const choices = !readOnly && (taxonomy?.[g.category] ?? []).length > 0;
        return (
          <section key={key} aria-label={titleOf(g)} style={{ borderTop: LINE, padding: '12px 0' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, alignItems: 'baseline' }}>
              <span style={{ fontSize: 14.5, fontWeight: 700, minWidth: 0, overflowWrap: 'anywhere' }}>{titleOf(g)}</span>
              <span style={{ fontSize: 13, color: MUTED, whiteSpace: 'nowrap' }}>{count(g.count, 'entry', 'entries')}</span>
            </div>
            <div style={{ display: 'flex', gap: 8, marginTop: 9 }}>
              {!readOnly && !g.needsChoice && (
                <button type="button" disabled={busy} style={strong} aria-label={`Looks right: ${titleOf(g)}`}
                        onClick={() => save(key, () => chooseForAll(entriesOf(g), g.subcategory))}>Looks right</button>
              )}
              <button type="button" style={quiet} aria-expanded={isOpen} aria-label={`${isOpen ? 'Hide' : 'Show'} ${titleOf(g)}`}
                      onClick={() => setOpen(isOpen ? null : key)}>{isOpen ? 'Hide' : 'Show'}</button>
            </div>
            {problem(key)}
            {isOpen && (
              <div style={{ marginTop: 10 }}>
                {choices && g.names.length > 1 && (
                  <label style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap', fontSize: 13.5, fontWeight: 600, color: MUTED, padding: '6px 0 10px' }}>
                    {g.needsChoice ? 'Set all to' : 'Change all to'}
                    <SubcategorySelect category={g.category} taxonomy={taxonomy} value={null} disabled={busy} style={select}
                                       name={g.needsChoice ? 'Set all to' : 'Change all to'}
                                       onChange={(v) => save(key, () => chooseForAll(entriesOf(g), v))} />
                  </label>
                )}
                {g.names.map((n) => (
                  <div key={n.entries[0].id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '6px 14px',
                                                      flexWrap: 'wrap', borderTop: LINE, padding: '9px 0' }}>
                    <span style={{ minWidth: 0, flex: '1 1 200px' }}>
                      <span style={{ display: 'block', fontSize: 14, fontWeight: 600, overflowWrap: 'anywhere' }}>{capitalize(n.label)}</span>
                      <span style={{ fontSize: 12.5, color: MUTED }}>
                        {n.entries.length === 1 ? `${fmtDayMonth(n.lastDate)} · ${fmtMoney(n.lastAmount)}`
                          : `${n.entries.length} times, last on ${fmtDayMonth(n.lastDate)}`}
                      </span>
                    </span>
                    {choices && (
                      <SubcategorySelect category={g.category} taxonomy={taxonomy} value={g.subcategory} disabled={busy} style={select}
                                         name={`Subcategory of ${n.label}`}
                                         onChange={(v) => save(key, () => chooseForAll(n.entries, v))} />
                    )}
                  </div>
                ))}
              </div>
            )}
          </section>
        );
      })}
    </div>
  );
}
