import { useState } from 'react';
import { capitalize, fmtDayShort, fmtMoney } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const RED = 'oklch(0.5 0.15 25)';
const btn = { padding: '7px 12px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', background: '#fff', cursor: 'pointer',
              fontFamily: 'inherit', fontSize: 13, fontWeight: 600, color: 'oklch(0.35 0.015 260)', whiteSpace: 'nowrap' };

/** Where entries wait, in words: the same app also opens in the Mac's own browser. */
export const placeName = (mobile) => (mobile ? 'this phone' : 'this browser');

/** "2 waiting": always in sight while there are any, because this device has the only copy. */
export function WaitingButton({ count, onOpen }) {
  if (count === 0) return null;
  return (
    <button type="button" onClick={onOpen} aria-label={`${count} waiting to be sent`}
            style={{ height: 36, padding: '0 12px', borderRadius: 999, cursor: 'pointer', fontSize: 12.5, fontWeight: 700, whiteSpace: 'nowrap',
                     fontFamily: 'inherit', border: '1px solid oklch(0.85 0.06 85)', background: 'oklch(0.96 0.03 85)', color: 'oklch(0.42 0.09 75)' }}>
      {count} waiting
    </button>
  );
}

/** What's waiting (Phase 13.4 part B), each with Remove, which asks once: there's no other copy. */
export function WaitingList({ items, onRemove }) {
  const [asking, setAsking] = useState(null);   // the id of "Remove it?"
  if (items.length === 0) return <p style={{ margin: 0, fontSize: 14, color: MUTED }}>Nothing is waiting. Everything has been sent.</p>;
  return (
    <ul aria-label="Waiting to be sent" style={{ margin: 0, padding: 0, listStyle: 'none' }}>
      {items.map(({ body, problem }, i) => {
        const name = capitalize(body.description) || body.category;
        return (
          <li key={body.id} style={{ padding: '11px 0', borderTop: i === 0 ? 'none' : '1px solid oklch(0.93 0.004 260)' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 14.5, fontWeight: 600, overflowWrap: 'anywhere' }}>{name}</div>
                <div style={{ fontSize: 13, color: MUTED }}>{fmtDayShort(body.date)}{name === body.category ? '' : ` · ${body.category}`}</div>
              </div>
              <span style={{ fontSize: 14.5, fontWeight: 600, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>{fmtMoney(body.amount)}</span>
              {asking !== body.id && (
                <button type="button" aria-label={`Remove ${name}`} style={btn} onClick={() => setAsking(body.id)}>Remove</button>
              )}
            </div>
            {asking === body.id && (
              <div role="alertdialog" aria-label={`Remove ${name}?`} style={{ display: 'flex', alignItems: 'center', gap: 8, marginTop: 8, flexWrap: 'wrap' }}>
                <span style={{ fontSize: 13.5, flex: '1 1 140px' }}>Remove it for good?</span>
                <button type="button" style={{ ...btn, border: 'none', background: RED, color: '#fff' }}
                        onClick={() => { setAsking(null); onRemove(body.id); }}>Remove it</button>
                <button type="button" style={btn} onClick={() => setAsking(null)}>Keep it</button>
              </div>
            )}
            {problem && <div style={{ marginTop: 6, fontSize: 13, color: RED }}>Not added yet: {problem}</div>}
          </li>
        );
      })}
    </ul>
  );
}

/** Instead of the figures while the Mac can't be reached: old ones would look like today's. */
export function CantReach({ trying: starting, canAdd, mobile, items, onAdd, onRemove, onRetry }) {
  const [retrying, setRetrying] = useState(false);
  const trying = starting || retrying;
  const retry = () => { setRetrying(true); onRetry().finally(() => setRetrying(false)); };
  return (
    <section aria-label="Connection" style={{ background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '20px 18px',
                                              maxWidth: 520, margin: '0 auto', boxSizing: 'border-box' }}>
      <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700 }}>{trying ? 'Reaching your Mac…' : "Can't reach your Mac"}</h2>
      <p style={{ margin: '8px 0 0', fontSize: 14.5, lineHeight: 1.5, color: 'oklch(0.4 0.012 260)' }}>
        {canAdd
          ? `You can still add expenses. They stay on ${placeName(mobile)} and are sent the next time you open the app and your Mac is awake.`
          : 'Your figures are on it. Wake it up, then try again.'}
      </p>
      <div style={{ display: 'flex', gap: 10, marginTop: 16, flexWrap: 'wrap' }}>
        {canAdd && (
          <button type="button" onClick={onAdd}
                  style={{ ...btn, padding: '11px 18px', fontSize: 14.5, border: 'none', background: 'oklch(0.28 0.02 260)', color: '#fff' }}>+ Add expense</button>
        )}
        {!trying && <button type="button" onClick={retry} style={{ ...btn, padding: '11px 18px', fontSize: 14.5 }}>Try again</button>}
      </div>
      {items.length > 0 && (
        <div style={{ marginTop: 20 }}>
          <h3 style={{ margin: '0 0 4px', fontSize: 13.5, fontWeight: 700, color: MUTED }}>{items.length} waiting on {placeName(mobile)}</h3>
          <WaitingList items={items} onRemove={onRemove} />
        </div>
      )}
    </section>
  );
}
