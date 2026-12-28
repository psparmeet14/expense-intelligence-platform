import { useState } from 'react';
import { useApi } from '../api/useApi.js';
import ReviewQueue from './ReviewQueue.jsx';
import SplitReview from './SplitReview.jsx';
import Transactions from './Transactions.jsx';

const count = (n, what) => `${n} ${what}${n === 1 ? '' : 's'}`;

/**
 * Activity (Phase 13.2): what's waiting for review — one row, opened in place, and gone when nothing
 * waits (13.4 part C) — then the ledger. The row sits first because the ledger pages on without end.
 */
export default function Activity({ refreshKey = 0, readOnly = false, onChanged }) {
  const [open, setOpen] = useState(false);
  const review = useApi('/api/review/groups', refreshKey);
  const splitQueue = useApi('/api/splits/queue', refreshKey);
  const groups = review.data ?? [];
  const splits = splitQueue.data?.items ?? [];
  const waiting = [groups.length > 0 && count(groups.length, 'group'), splits.length > 0 && count(splits.length, 'split')]
    .filter(Boolean).join(', ');

  return (
    <>
      {waiting && (
        <section aria-label="To review" style={{ marginBottom: 16 }}>
          <button type="button" onClick={() => setOpen((o) => !o)} aria-expanded={open}
                  style={{ width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, cursor: 'pointer',
                           background: 'var(--card)', border: '1px solid var(--line)', borderRadius: 12, padding: '14px 18px',
                           font: 'inherit', fontSize: 16, fontWeight: 700, color: 'var(--text)', textAlign: 'left' }}>
            <span>To review <span style={{ fontWeight: 500, color: 'var(--muted)' }}>· {waiting} · optional</span></span>
            <span aria-hidden="true" style={{ color: 'var(--muted)', fontSize: 13, whiteSpace: 'nowrap' }}>{open ? 'Hide ▴' : 'Show ▾'}</span>
          </button>
          {open && (
            <div style={{ marginTop: 14, display: 'grid', gap: 16 }}>
              {groups.length > 0 && <ReviewQueue groups={groups} loading={review.loading} readOnly={readOnly} onSaved={onChanged} />}
              {splits.length > 0 && <SplitReview readOnly={readOnly} onDone={() => onChanged?.()} />}
            </div>
          )}
        </section>
      )}
      <Transactions refreshKey={refreshKey} readOnly={readOnly} onChanged={onChanged} />
    </>
  );
}
