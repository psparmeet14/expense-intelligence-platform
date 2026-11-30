import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import { reviewTransaction } from '../api/review.js';
import { fmtINR } from '../lib/format.js';
import { useIsMobile } from '../lib/useIsMobile.js';
import SubcategorySelect from './SubcategorySelect.jsx';

const th = { textAlign: 'left', padding: '8px 10px', fontSize: 11, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)', borderBottom: '1px solid oklch(0.92 0.004 260)', whiteSpace: 'nowrap' };
const td = { padding: '8px 10px', fontSize: 13, borderBottom: '1px solid oklch(0.95 0.003 260)', verticalAlign: 'middle' };
const btn = { padding: '5px 10px', borderRadius: 7, border: '1px solid transparent', fontSize: 12.5, fontWeight: 600, cursor: 'pointer' };

/**
 * One queue row: local edit state for merchant + subcategory, then confirm/reject.
 * `mobile` switches ONLY the rendering (table row vs card) — the state and the
 * act() handler are shared verbatim between both layouts.
 */
function ReviewRow({ row, taxonomy, onDone, readOnly, mobile }) {
  const [merchant, setMerchant] = useState(row.merchant ?? '');
  const [subcategory, setSubcategory] = useState(row.subcategory ?? null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const hasChildren = ((taxonomy && taxonomy[row.category]) || []).length > 0;
  const confirmDisabled = readOnly || busy || (hasChildren && !subcategory);

  async function act(action) {
    setBusy(true);
    setError(null);
    try {
      await reviewTransaction(row.id, {
        action,
        version: row.version,
        merchant: merchant.trim() || null,
        subcategory,
      });
      onDone(row.id);
    } catch (err) {
      // 409 = someone (or a batch) changed the row since this list loaded — reload to re-sync;
      // 403 = the demo role hit the server-side write gate (the disabled UI is advisory only)
      setError(err.status === 409 ? `${err.message} — reload the queue`
        : err.status === 403 ? 'read-only demo — reviewing needs the owner account'
        : err.message);
      setBusy(false);
    }
  }

  if (mobile) {
    const fieldLabel = { fontSize: 10.5, fontWeight: 600, letterSpacing: '.05em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)', marginBottom: 3 };
    return (
      <div style={{ border: '1px solid oklch(0.93 0.004 260)', borderRadius: 10, padding: '12px 14px', marginBottom: 10, opacity: busy ? 0.45 : 1 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', gap: 10, fontVariantNumeric: 'tabular-nums' }}>
          <span style={{ fontSize: 12.5, fontWeight: 600, color: 'oklch(0.42 0.01 260)' }}>{row.date}</span>
          <span style={{ fontSize: 14, fontWeight: 700 }}>{fmtINR(row.amount)}</span>
        </div>
        <div style={{ marginTop: 4, fontSize: 13.5, overflowWrap: 'break-word' }}>
          {row.description || <i style={{ color: 'oklch(0.65 0.01 260)' }}>(no description)</i>}
        </div>
        <div style={{ marginTop: 4, display: 'flex', justifyContent: 'space-between', fontSize: 12.5, color: 'oklch(0.55 0.012 260)' }}>
          <span>{row.category}</span>
          <span>conf. {row.confidence != null ? Number(row.confidence).toFixed(2) : '—'}</span>
        </div>
        <div style={{ marginTop: 10 }}>
          <div style={fieldLabel}>Merchant</div>
          <input value={merchant} placeholder="(none)" onChange={(e) => setMerchant(e.target.value)}
                 style={{ width: '100%', boxSizing: 'border-box', padding: '7px 9px', borderRadius: 7, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14 }} />
        </div>
        <div style={{ marginTop: 8 }}>
          <div style={fieldLabel}>Subcategory</div>
          <SubcategorySelect category={row.category} taxonomy={taxonomy} value={subcategory} onChange={setSubcategory} />
        </div>
        <div style={{ marginTop: 12, display: 'flex', gap: 8 }}>
          <button type="button" disabled={confirmDisabled} onClick={() => act('CONFIRM')}
                  title={readOnly ? 'Demo is read-only' : confirmDisabled && !busy ? 'Pick a subcategory first' : undefined}
                  style={{ ...btn, flex: 1, background: confirmDisabled ? 'oklch(0.94 0.01 150)' : 'oklch(0.55 0.12 150)', color: confirmDisabled ? 'oklch(0.6 0.02 150)' : '#fff' }}>
            Confirm
          </button>
          <button type="button" disabled={readOnly || busy} onClick={() => act('REJECT')}
                  title={readOnly ? 'Demo is read-only' : undefined}
                  style={{ ...btn, flex: 1, background: '#fff', color: readOnly ? 'oklch(0.7 0.05 25)' : 'oklch(0.5 0.13 25)', borderColor: 'oklch(0.85 0.05 25)', cursor: readOnly ? 'default' : 'pointer' }}>
            Reject
          </button>
        </div>
        {error && <div style={{ marginTop: 6, fontSize: 12, color: 'oklch(0.5 0.15 25)' }}>{error}</div>}
      </div>
    );
  }

  return (
    <tr style={busy ? { opacity: 0.45 } : undefined}>
      <td style={{ ...td, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>{row.date}</td>
      <td style={{ ...td, maxWidth: 330, overflowWrap: 'break-word' }}>{row.description || <i style={{ color: 'oklch(0.65 0.01 260)' }}>(no description)</i>}</td>
      <td style={{ ...td, whiteSpace: 'nowrap', textAlign: 'right', fontVariantNumeric: 'tabular-nums' }}>{fmtINR(row.amount)}</td>
      <td style={{ ...td, whiteSpace: 'nowrap' }}>{row.category}</td>
      <td style={td}>
        <input
          value={merchant}
          placeholder="(none)"
          onChange={(e) => setMerchant(e.target.value)}
          style={{ width: 130, padding: '4px 6px', borderRadius: 6, border: '1px solid oklch(0.88 0.006 260)', fontSize: 13 }}
        />
      </td>
      <td style={td}>
        <SubcategorySelect category={row.category} taxonomy={taxonomy} value={subcategory} onChange={setSubcategory} />
      </td>
      <td style={{ ...td, textAlign: 'right', fontVariantNumeric: 'tabular-nums', color: 'oklch(0.55 0.012 260)' }}>
        {row.confidence != null ? Number(row.confidence).toFixed(2) : '—'}
      </td>
      <td style={{ ...td, whiteSpace: 'nowrap' }}>
        <button type="button" disabled={confirmDisabled} onClick={() => act('CONFIRM')}
                title={readOnly ? 'Demo is read-only' : confirmDisabled && !busy ? 'Pick a subcategory first' : undefined}
                style={{ ...btn, background: confirmDisabled ? 'oklch(0.94 0.01 150)' : 'oklch(0.55 0.12 150)', color: confirmDisabled ? 'oklch(0.6 0.02 150)' : '#fff', marginRight: 6 }}>
          Confirm
        </button>
        <button type="button" disabled={readOnly || busy} onClick={() => act('REJECT')}
                title={readOnly ? 'Demo is read-only' : undefined}
                style={{ ...btn, background: '#fff', color: readOnly ? 'oklch(0.7 0.05 25)' : 'oklch(0.5 0.13 25)', borderColor: 'oklch(0.85 0.05 25)', cursor: readOnly ? 'default' : 'pointer' }}>
          Reject
        </button>
        {error && <div style={{ marginTop: 4, fontSize: 12, color: 'oklch(0.5 0.15 25)', maxWidth: 220 }}>{error}</div>}
      </td>
    </tr>
  );
}

/**
 * Task 3 review queue: every pending_review categorization, oldest first. Edits are
 * per-row and local until Confirm; the server re-validates everything (the dropdown
 * mirroring the taxonomy is UX, not the enforcement).
 */
export default function ReviewQueue({ readOnly = false }) {
  const queue = useApi('/api/review/queue');
  const taxonomyRes = useApi('/api/taxonomy');
  const [resolved, setResolved] = useState(new Set());
  const mobile = useIsMobile();

  if (queue.error) return <div style={{ padding: 24, color: 'oklch(0.5 0.15 25)' }}>Failed to load the queue: {String(queue.error.message)}</div>;
  if (queue.loading || taxonomyRes.loading) return <div style={{ padding: 24, color: 'oklch(0.55 0.012 260)' }}>Loading review queue…</div>;

  const items = (queue.data?.items ?? []).filter((r) => !resolved.has(r.id));

  return (
    <div style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '16px 18px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', marginBottom: 10, flexWrap: 'wrap', gap: 8 }}>
        <div>
          <div style={{ fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: 'oklch(0.6 0.012 260)' }}>Review</div>
          <h2 style={{ margin: '2px 0 0', fontSize: 18, fontWeight: 700 }}>Pending categorizations — {items.length}</h2>
        </div>
        <div style={{ fontSize: 12.5, color: 'oklch(0.55 0.012 260)' }}>
          Confirm teaches the rule layer; Reject keeps the row for audit. Category is fixed.
        </div>
      </div>
      {items.length === 0 ? (
        <div style={{ padding: '28px 0', textAlign: 'center', color: 'oklch(0.55 0.012 260)' }}>
          Queue is empty — everything is confirmed or rejected. 🎉
        </div>
      ) : mobile ? (
        // Card list: the page scrolls (no nested scroll areas on touch).
        <div>
          {items.map((row) => (
            <ReviewRow key={row.id} row={row} taxonomy={taxonomyRes.data} readOnly={readOnly} mobile
                       onDone={(id) => setResolved((prev) => new Set(prev).add(id))} />
          ))}
        </div>
      ) : (
        <div style={{ maxHeight: '68vh', overflowY: 'auto', overflowX: 'auto' }}>
          <table style={{ borderCollapse: 'collapse', width: '100%' }}>
            <thead>
              <tr>
                <th style={th}>Date</th><th style={th}>Description</th><th style={{ ...th, textAlign: 'right' }}>Amount</th>
                <th style={th}>Category</th><th style={th}>Merchant</th><th style={th}>Subcategory</th>
                <th style={{ ...th, textAlign: 'right' }}>Conf.</th><th style={th}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {items.map((row) => (
                <ReviewRow key={row.id} row={row} taxonomy={taxonomyRes.data} readOnly={readOnly}
                           onDone={(id) => setResolved((prev) => new Set(prev).add(id))} />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
