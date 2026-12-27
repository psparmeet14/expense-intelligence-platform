import { useEffect, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { chooseSubcategory, getEntry } from '../api/entry.js';
import { payFrom } from '../api/setAsides.js';
import { useIsMobile } from '../lib/useIsMobile.js';
import { capitalize, fmtDayLong, fmtMoney } from '../lib/format.js';
import AddTransaction from './AddTransaction.jsx';
import PayFromSelect, { paySources } from './PayFromSelect.jsx';
import Sheet from './Sheet.jsx';
import SubcategorySelect from './SubcategorySelect.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.15 25)';
const field = { width: '100%', padding: '9px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 16, boxSizing: 'border-box', background: '#fff', fontFamily: 'inherit', color: 'inherit' };
const label = { display: 'block', fontSize: 12.5, fontWeight: 600, color: MUTED, marginBottom: 5 };

/**
 * One Activity line, opened (Phase 13.4). An entry made in the app gets the whole form, and Delete.
 * An imported one came from the spreadsheet, so only its subcategory and what it's paid from can
 * change, each saved as it's picked. `onChanged(text)` closes the sheet; without text it stays.
 */
export default function EntrySheet({ line, onClose, onChanged }) {
  const mobile = useIsMobile();
  const [entry, setEntry] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    const ctrl = new AbortController();
    getEntry(line.txnId, ctrl.signal).then(setEntry)
      .catch((err) => { if (err.name !== 'AbortError') setError(err.message); });
    return () => ctrl.abort();
  }, [line.txnId]);

  return (
    <Sheet title={line.app ? 'Change entry' : 'Imported entry'} mobile={mobile} onClose={onClose}>
      {error && <div role="alert" style={{ fontSize: 14, color: RED }}>{error}</div>}
      {!entry && !error && <div style={{ fontSize: 14, color: MUTED }}>Loading…</div>}
      {entry?.app && <AddTransaction entry={entry} mobile={mobile} onChanged={onChanged} />}
      {entry && !entry.app && <Imported line={line} entry={entry} onEntry={setEntry} onChanged={onChanged} />}
    </Sheet>
  );
}

function Imported({ line, entry, onEntry, onChanged }) {
  const taxonomy = useApi('/api/taxonomy').data;
  const setAsides = useApi('/api/set-asides').data?.items ?? [];
  const [busy, setBusy] = useState(false);
  const [said, setSaid] = useState(null);   // { text, bad }
  const item = line.itemId == null ? null : entry.items.find((i) => i.id === line.itemId);
  const sources = paySources(setAsides, entry);

  async function save(change) {
    setBusy(true);
    setSaid(null);
    try {
      onEntry(await change());
      setSaid({ text: 'Saved.' });
      onChanged?.();
    } catch (err) {
      setSaid({ text: err.status === 403 ? 'Read-only demo — sign in as owner to change this.' : err.message, bad: true });
    } finally {
      setBusy(false);
    }
  }

  const hasSubcategories = (taxonomy?.[entry.category] ?? []).length > 0;
  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, fontSize: 17, fontWeight: 700 }}>
        <span style={{ minWidth: 0, overflowWrap: 'anywhere' }}>{capitalize(line.label)}</span>
        <span style={{ whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>{fmtMoney(line.amount)}</span>
      </div>
      <div style={{ fontSize: 13.5, color: MUTED, marginTop: 4 }}>
        {[fmtDayLong(entry.date), entry.category, entry.txnType !== 'expense' && entry.txnType, entry.merchant].filter(Boolean).join(' · ')}
      </div>
      {line.splitItem && <div style={{ fontSize: 13, color: MUTED, marginTop: 4, overflowWrap: 'anywhere' }}>Part of: {line.entry}</div>}

      {hasSubcategories && (
        <div style={{ marginTop: 16 }}>
          <span style={label}>Subcategory</span>
          <SubcategorySelect category={entry.category} taxonomy={taxonomy} value={item ? item.subcategory : entry.subcategory} style={field}
                             onChange={(v) => v && !busy && save(() => chooseSubcategory(entry.id, { version: entry.version, itemId: item?.id ?? null, subcategory: v }))} />
        </div>
      )}
      {entry.txnType === 'expense' && sources.length > 0 && (
        <div style={{ marginTop: 14 }}>
          <label style={label} htmlFor="payFrom">Pay from{line.splitItem ? ' (the whole entry)' : ''}</label>
          <PayFromSelect sources={sources} value={entry.setAsideId == null ? '' : String(entry.setAsideId)} disabled={busy} style={field}
                         onChange={(v) => save(() => payFrom(entry.id, v === '' ? null : Number(v)).then(() => getEntry(entry.id)))} />
        </div>
      )}
      <p style={{ fontSize: 13, color: MUTED, margin: '14px 0 0' }}>
        This came from your spreadsheet, so its amount, day and category stay as they are.
      </p>
      {said && <div role={said.bad ? 'alert' : 'status'} style={{ marginTop: 10, fontSize: 13.5, fontWeight: 600, color: said.bad ? RED : 'oklch(0.48 0.12 150)' }}>{said.text}</div>}
    </div>
  );
}
