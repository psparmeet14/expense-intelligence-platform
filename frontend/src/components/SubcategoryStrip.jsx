import { fmtINR } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';

/**
 * Phase 2.5: the subcategory split for one (month, category) — one slim bar per
 * bucket, totals + share from the endpoint ONLY (never recomputed client-side).
 * A null subcategory is the "(uncategorized)" bucket (untrusted or absent labels),
 * rendered muted and last (the endpoint already orders it). Clicking a bar calls
 * onSelect(bucketValue) — the parent filters its row list; clicking the selected
 * bar again clears (parent toggles).
 */
export default function SubcategoryStrip({ items, selected, onSelect }) {
  if (!items || items.length === 0) return null;
  // a single all-(uncategorized) bucket says nothing — skip the strip (e.g. Rent)
  if (items.length === 1 && items[0].subcategory == null) return null;

  const hasSelection = selected !== undefined;

  return (
    <div data-testid="subcategory-strip" style={{ marginBottom: 14 }}>
      <div style={{ fontSize: 11, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: MUTED, marginBottom: 6 }}>
        By subcategory{hasSelection && ' · filtered'}
      </div>
      {items.map((it) => {
        const bucket = it.subcategory ?? null;
        const isUncat = bucket === null;
        const isSelected = hasSelection && Object.is(selected, bucket);
        const dimmed = hasSelection && !isSelected;
        return (
          <button
            key={isUncat ? '__uncategorized__' : bucket}
            type="button"
            onClick={() => onSelect(bucket)}
            title={isSelected ? 'Click to clear the filter' : 'Click to filter the rows below'}
            style={{
              display: 'flex', alignItems: 'center', gap: 8, width: '100%', padding: '3px 4px',
              marginBottom: 2, border: 'none', borderRadius: 6, cursor: 'pointer', textAlign: 'left',
              background: isSelected ? 'oklch(0.95 0.015 255)' : 'transparent',
              opacity: dimmed ? 0.45 : 1,
            }}
          >
            <span style={{ flex: '0 1 118px', minWidth: 70, fontSize: 12, fontWeight: isUncat ? 400 : 600, color: isUncat ? MUTED : 'oklch(0.36 0.01 260)', fontStyle: isUncat ? 'italic' : 'normal', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {isUncat ? '(uncategorized)' : bucket}
            </span>
            <span style={{ flex: 1, height: 8, borderRadius: 4, background: 'oklch(0.945 0.004 260)', overflow: 'hidden' }}>
              <span style={{ display: 'block', height: '100%', width: `${Math.max(Number(it.pctOfCategory) || 0, 1.5)}%`, borderRadius: 4, background: isUncat ? 'oklch(0.8 0.006 260)' : 'oklch(0.62 0.09 255)' }} />
            </span>
            <span style={{ flex: 'none', fontSize: 12, fontWeight: 600, fontVariantNumeric: 'tabular-nums' }}>{fmtINR(it.total)}</span>
            <span style={{ flex: 'none', width: 44, fontSize: 11.5, color: MUTED, textAlign: 'right', fontVariantNumeric: 'tabular-nums' }}>
              {isSelected ? '✕ clear' : `${it.pctOfCategory}%`}
            </span>
          </button>
        );
      })}
    </div>
  );
}
