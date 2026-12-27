import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import ReviewQueue from './ReviewQueue.jsx';
import SplitReview from './SplitReview.jsx';
import Transactions from './Transactions.jsx';

/**
 * Activity (Phase 13.2): what's waiting for review — one row with its count, opened in place (13.4
 * makes reviewing lighter) — then the ledger. The row sits first because the ledger pages on
 * without end. The count re-reads when the section closes.
 */
export default function Activity({ refreshKey = 0, readOnly = false, onChanged }) {
  const [open, setOpen] = useState(false);
  const [countVersion, setCountVersion] = useState(0);
  const review = useApi('/api/review/queue', refreshKey + countVersion);
  const splits = useApi('/api/splits/queue', refreshKey + countVersion);
  const loaded = review.data && splits.data;
  const count = loaded ? (review.data.items?.length ?? 0) + (splits.data.items?.length ?? 0) : null;

  function toggle() {
    if (open) setCountVersion((v) => v + 1);
    setOpen((o) => !o);
  }

  return (
    <>
      <section aria-label="To review" style={{ marginBottom: 16 }}>
        <button type="button" onClick={toggle} aria-expanded={open}
                style={{ width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center', cursor: 'pointer',
                         background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '14px 18px',
                         font: 'inherit', fontSize: 15, fontWeight: 700, color: 'oklch(0.28 0.01 260)' }}>
          <span>To review{count != null ? ` (${count})` : ''}</span>
          <span aria-hidden="true" style={{ color: 'oklch(0.55 0.012 260)', fontSize: 13 }}>{open ? 'Hide ▴' : 'Show ▾'}</span>
        </button>
        {open && (
          <div style={{ marginTop: 14 }}>
            <ReviewQueue readOnly={readOnly} />
            <SplitReview readOnly={readOnly} />
          </div>
        )}
      </section>
      <Transactions refreshKey={refreshKey} readOnly={readOnly} onChanged={onChanged} />
    </>
  );
}
