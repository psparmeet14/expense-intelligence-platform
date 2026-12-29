import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { reviewSplit } from '../api/split.js';
import { fmtINR } from '../lib/format.js';
import SubcategorySelect from './SubcategorySelect.jsx';
import { MUTED, RED, caption, card, field, mainButton, off, plainButton, small, tag } from '../lib/ui.js';

const box = { ...field, width: 'auto', padding: '6px 8px', fontSize: 13 };
const btn = { ...plainButton, ...small };

/** Integer paise — exact money math client-side (mirrors the server's BigDecimal gate). */
const paise = (v) => Math.round(Number(v || 0) * 100);

/**
 * One split proposal: editable item rows + the live remaining-balance chip. Confirm is
 * enabled ONLY at exactly zero remaining — the client mirror of the server's exact-sum
 * gate (which re-validates regardless).
 */
function SplitCard({ entry, taxonomy, onDone, readOnly }) {
  const [items, setItems] = useState(entry.proposedItems.length > 0
    ? entry.proposedItems.map((i) => ({ label: i.label, amount: String(i.amount), subcategory: i.subcategory ?? null }))
    : [{ label: '', amount: '', subcategory: null }, { label: '', amount: '', subcategory: null }]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const remaining = paise(entry.amount) - items.reduce((s, i) => s + paise(i.amount), 0);
  const itemsValid = items.length >= 2
    && items.every((i) => i.label.trim() !== '' && Number(i.amount) > 0);
  const confirmDisabled = readOnly || busy || !itemsValid || remaining !== 0;

  const update = (idx, patch) => setItems((prev) => prev.map((it, i) => (i === idx ? { ...it, ...patch } : it)));
  const remove = (idx) => setItems((prev) => prev.filter((_, i) => i !== idx));
  const add = () => setItems((prev) => [...prev, { label: '', amount: '', subcategory: null }]);

  async function act(action) {
    setBusy(true);
    setError(null);
    try {
      await reviewSplit(entry.txnId, {
        action,
        version: entry.version,
        items: action === 'CONFIRM'
          ? items.map((i) => ({ label: i.label.trim(), amount: Number(i.amount), subcategory: i.subcategory }))
          : null,
      });
      onDone(entry.txnId);
    } catch (err) {
      // 409 = stale queue; 403 = the demo role hit the server-side write gate
      setError(err.status === 409 ? `${err.message} — reload the queue`
        : err.status === 403 ? 'read-only demo — reviewing needs the owner account'
        : err.message);
      setBusy(false);
    }
  }

  return (
    <div style={{ border: '1px solid var(--line)', borderRadius: 10, padding: '12px 14px', marginBottom: 12, opacity: busy ? 0.45 : 1 }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, flexWrap: 'wrap', alignItems: 'baseline' }}>
        <div style={{ minWidth: 0 }}>
          <span style={{ fontSize: 13, fontWeight: 600, color: 'var(--text)', marginRight: 8, fontVariantNumeric: 'tabular-nums' }}>{entry.date}</span>
          <span style={{ fontSize: 13, color: 'var(--text)', wordBreak: 'break-word' }}>{entry.description}</span>
        </div>
        <div style={{ fontSize: 14, fontWeight: 700, whiteSpace: 'nowrap' }}>
          {fmtINR(entry.amount)} <span style={{ fontSize: 12, fontWeight: 500, color: MUTED }}>· {entry.category}</span>
        </div>
      </div>

      <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 6 }}>
        {items.map((it, idx) => (
          <div key={idx} style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
            <input aria-label={`Item ${idx + 1} label`} value={it.label} placeholder="item"
                   onChange={(e) => update(idx, { label: e.target.value })} style={{ ...box, flex: '1 1 140px' }} />
            <input aria-label={`Item ${idx + 1} amount`} type="number" min="0" step="0.01" value={it.amount} placeholder="0.00"
                   onChange={(e) => update(idx, { amount: e.target.value })} style={{ ...box, width: 96, textAlign: 'right' }} />
            <SubcategorySelect category={entry.category} taxonomy={taxonomy}
                               value={it.subcategory} onChange={(v) => update(idx, { subcategory: v })} />
            <button type="button" aria-label={`Remove item ${idx + 1}`} onClick={() => remove(idx)} disabled={busy}
                    style={{ ...btn, color: MUTED, padding: '4px 9px' }}>✕</button>
          </div>
        ))}
      </div>

      <div style={{ marginTop: 10, display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
        <button type="button" onClick={add} disabled={busy}
                style={btn}>
          + item
        </button>
        <span aria-label="remaining balance"
              style={{ ...tag(remaining === 0 ? 'left' : 'heading'), fontSize: 13, padding: '3px 10px', fontVariantNumeric: 'tabular-nums' }}>
          {remaining === 0 ? 'balanced ✓' : `${fmtINR(Math.abs(remaining) / 100)} ${remaining > 0 ? 'remaining' : 'over'}`}
        </span>
        <span style={{ flex: 1 }} />
        <button type="button" disabled={confirmDisabled} onClick={() => act('CONFIRM')}
                title={readOnly ? 'Demo is read-only' : confirmDisabled && !busy ? 'Items must sum to the row amount exactly' : undefined}
                style={{ ...mainButton, ...small, ...(confirmDisabled ? off : null) }}>
          Confirm split
        </button>
        <button type="button" disabled={readOnly || busy} onClick={() => act('REJECT')}
                title={readOnly ? 'Demo is read-only' : undefined}
                style={{ ...btn, color: RED, ...(readOnly ? off : null) }}>
          Don't split
        </button>
      </div>
      {error && <div style={{ marginTop: 6, fontSize: 12, color: 'var(--over)' }}>{error}</div>}
    </div>
  );
}

/**
 * Phase 5 split-review queue: proposals that failed the exact-sum gate. Every edit is
 * local until Confirm; the server re-validates the zero-balance rule regardless. Shows nothing when
 * none is left.
 */
export default function SplitReview({ readOnly = false, onDone }) {
  const queue = useApi('/api/splits/queue');
  const taxonomyRes = useApi('/api/taxonomy');
  const [resolved, setResolved] = useState(new Set());

  if (queue.error) return null;   // split review is additive — never block the page on it
  if (queue.loading || taxonomyRes.loading) return null;

  const entries = (queue.data?.items ?? []).filter((e) => !resolved.has(e.txnId));
  if (entries.length === 0) return null;

  return (
    <div style={card}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', marginBottom: 10, flexWrap: 'wrap', gap: 8 }}>
        <div>
          <div style={caption}>Splits</div>
          <h2 style={{ margin: '2px 0 0', fontSize: 18, fontWeight: 700 }}>Proposed line-item splits — {entries.length}</h2>
        </div>
        <div style={{ fontSize: 13, color: MUTED }}>
          Items must sum to the row amount exactly · the row itself is never changed
        </div>
      </div>
      {entries.map((e) => (
        <SplitCard key={e.txnId} entry={e} taxonomy={taxonomyRes.data} readOnly={readOnly}
                   onDone={(id) => { setResolved((prev) => new Set(prev).add(id)); onDone?.(); }} />
      ))}
    </div>
  );
}
