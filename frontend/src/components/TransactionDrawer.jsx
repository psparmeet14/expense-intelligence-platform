import { useEffect, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { fmtINR, monthLabel, fmtDayMonth } from '../lib/format.js';
import { categoryColor } from '../lib/palette.js';
import SubcategoryStrip from './SubcategoryStrip.jsx';

/**
 * The client-side mirror of the server's trust boundary (Phase 2.5): a row's label
 * only counts under its subcategory when the categorization is trusted; otherwise it
 * belongs to the "(uncategorized)" bucket — exactly how the by-subcategory endpoint
 * groups, so strip counts and filtered rows always agree.
 */
const trustedBucket = (row) =>
  (row.categorizationStatus === 'AUTO_CONFIRMED' || row.categorizationStatus === 'HUMAN_CONFIRMED')
    ? (row.subcategory ?? null)
    : null;

const MUTED = 'oklch(0.52 0.012 260)';

const rowShimmer = {
  height: 52,
  borderRadius: 8,
  marginBottom: 8,
  background: 'linear-gradient(90deg,oklch(0.94 0.004 260) 25%,oklch(0.965 0.004 260) 37%,oklch(0.94 0.004 260) 63%)',
  backgroundSize: '900px 100%',
  animation: 'shimmer 1.4s infinite linear',
};

/**
 * Side panel listing the transaction rows for one category + month (spec §5).
 * Reads only the pre-aggregated endpoint — no client aggregation. The header's
 * total/count come straight from the response (no second call). Descriptions
 * are shown as raw notes, not itemized (spec §2 day-grain caveat).
 */
export default function TransactionDrawer({ month, category, txnType, onClose }) {
  // Spend drawers pass txnType='expense' so the total matches the donut slice.
  const typeQuery = txnType ? `&txnType=${encodeURIComponent(txnType)}` : '';
  const url = `/api/transactions?month=${month}&category=${encodeURIComponent(category)}${typeQuery}`;
  const { data, loading, error } = useApi(url);
  // The subcategory split (same filters). If this call fails the strip just doesn't
  // render — the row list must never depend on it.
  const strip = useApi(`/api/summary/by-subcategory?month=${month}&category=${encodeURIComponent(category)}${typeQuery}`);

  // Click-to-filter: undefined = no filter; a string or null (= "(uncategorized)")
  // selects one bucket. Presentation-only — totals stay the endpoint's.
  const [selectedBucket, setSelectedBucket] = useState(undefined);
  useEffect(() => { setSelectedBucket(undefined); }, [url]);

  // Close on Escape.
  useEffect(() => {
    const onKey = (e) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  const items = data?.items ?? [];
  const visibleItems = selectedBucket === undefined
    ? items
    : items.filter((it) => Object.is(trustedBucket(it), selectedBucket));

  return (
    <div
      onClick={onClose}
      style={{ position: 'fixed', inset: 0, background: 'oklch(0.2 0.01 260 / 0.28)', display: 'flex', justifyContent: 'flex-end', zIndex: 50 }}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={`Transactions for ${category}, ${monthLabel(month)}`}
        style={{ width: 'min(460px, 92vw)', height: '100%', background: '#fff', boxShadow: '-8px 0 24px oklch(0.4 0.02 260 / 0.12)', display: 'flex', flexDirection: 'column', overflow: 'hidden' }}
      >
        {/* Header */}
        <div style={{ padding: '20px 22px 16px', borderBottom: '1px solid oklch(0.93 0.004 260)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 12 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 10, minWidth: 0 }}>
              <span style={{ width: 12, height: 12, borderRadius: 3, background: categoryColor(category), flex: 'none' }} />
              <div style={{ minWidth: 0 }}>
                <div style={{ fontSize: 16, fontWeight: 700, letterSpacing: '-0.01em', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{category}</div>
                <div style={{ fontSize: 12.5, color: MUTED, marginTop: 1 }}>{monthLabel(month)}</div>
              </div>
            </div>
            <button
              onClick={onClose}
              aria-label="Close"
              style={{ flex: 'none', width: 30, height: 30, border: '1px solid oklch(0.9 0.004 260)', background: '#fff', borderRadius: 8, fontSize: 16, lineHeight: 1, color: 'oklch(0.45 0.01 260)', cursor: 'pointer' }}
            >
              ✕
            </button>
          </div>
          {!loading && !error && data && (
            <div style={{ marginTop: 14, display: 'flex', alignItems: 'baseline', gap: 10 }}>
              <span style={{ fontSize: 22, fontWeight: 700, letterSpacing: '-0.01em' }}>{fmtINR(data.total)}</span>
              <span style={{ fontSize: 13, color: MUTED }}>· {data.count} {data.count === 1 ? 'transaction' : 'transactions'}</span>
            </div>
          )}
        </div>

        {/* Body */}
        <div style={{ flex: 1, overflowY: 'auto', padding: '14px 22px 22px' }}>
          {loading && (
            <div><div style={rowShimmer} /><div style={rowShimmer} /><div style={rowShimmer} /></div>
          )}

          {!loading && error && (
            <div style={{ padding: '40px 0', textAlign: 'center', color: 'oklch(0.5 0.14 27)', fontSize: 14, fontWeight: 600 }}>
              Could not load transactions — {String(error.message || error)}
            </div>
          )}

          {!loading && !error && items.length === 0 && (
            <div style={{ padding: '48px 0', textAlign: 'center', color: 'oklch(0.6 0.012 260)' }}>
              <div style={{ width: 34, height: 34, borderRadius: '50%', border: '2px dashed oklch(0.82 0.008 260)', margin: '0 auto 12px' }} />
              <div style={{ fontSize: 14, fontWeight: 600, color: 'oklch(0.42 0.01 260)' }}>No transactions in {category}</div>
              <div style={{ fontSize: 13, marginTop: 3 }}>Nothing recorded for {monthLabel(month)}.</div>
            </div>
          )}

          {!loading && !error && items.length > 0 && (
            <>
              {!strip.loading && !strip.error && (
                <SubcategoryStrip
                  items={strip.data?.items}
                  selected={selectedBucket}
                  onSelect={(bucket) => setSelectedBucket(
                    (prev) => (prev !== undefined && Object.is(prev, bucket)) ? undefined : bucket)}
                />
              )}
              <div style={{ fontSize: 11.5, color: MUTED, lineHeight: 1.5, marginBottom: 12 }}>
                Each row is a day's total; split rows show their confirmed items indented.
                {selectedBucket !== undefined && (
                  <> Showing {visibleItems.length} of {items.length} rows.</>
                )}
              </div>
              <div style={{ display: 'flex', flexDirection: 'column' }}>
                {visibleItems.map((it, i) => (
                  <div key={`${it.date}-${i}`} style={{ display: 'flex', gap: 12, padding: '11px 0', borderBottom: '1px solid oklch(0.955 0.003 260)' }}>
                    <div style={{ width: 52, flex: 'none', fontSize: 12.5, fontWeight: 600, color: 'oklch(0.42 0.01 260)', paddingTop: 1 }}>
                      {fmtDayMonth(it.date)}
                    </div>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ fontSize: 13, color: 'oklch(0.34 0.01 260)', lineHeight: 1.45, wordBreak: 'break-word' }}>
                        {it.description || <span style={{ color: MUTED, fontStyle: 'italic' }}>no note</span>}
                      </div>
                      {it.merchant && (
                        <div style={{ fontSize: 11.5, color: MUTED, marginTop: 2 }}>{it.merchant}</div>
                      )}
                      {/* Phase 5: confirmed line items, indented. Presentation only — the
                          parent amount on the right stays the row's financial truth. */}
                      {it.items?.length > 0 && (
                        <ul style={{ margin: '5px 0 0', padding: 0, listStyle: 'none', borderLeft: '2px solid oklch(0.92 0.004 260)' }}>
                          {it.items.map((li, j) => (
                            <li key={j} style={{ display: 'flex', justifyContent: 'space-between', gap: 10, padding: '2px 0 2px 10px', fontSize: 12, color: MUTED }}>
                              <span style={{ minWidth: 0, overflowWrap: 'break-word' }}>
                                {li.label}
                                {li.subcategory && <span style={{ marginLeft: 6, fontSize: 10.5, color: 'oklch(0.55 0.06 255)' }}>{li.subcategory}</span>}
                              </span>
                              <span style={{ flex: 'none', fontVariantNumeric: 'tabular-nums' }}>{fmtINR(li.amount)}</span>
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                    <div style={{ flex: 'none', fontSize: 14, fontWeight: 600, letterSpacing: '-0.01em', textAlign: 'right' }}>
                      {fmtINR(it.amount)}
                    </div>
                  </div>
                ))}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
