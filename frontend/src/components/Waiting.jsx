import { useState } from 'react';
import { capitalize, fmtDayShort, fmtMoney } from '../lib/format.js';
import { LINE, MUTED, RED, card, dangerButton, heading, mainButton, plainButton, small } from '../lib/ui.js';

const btn = { ...plainButton, ...small };

/** Where entries wait, in words: the same app also opens in the Mac's own browser. */
export const placeName = (mobile) => (mobile ? 'this phone' : 'this browser');

/** "2 waiting": always in sight while there are any, because this device has the only copy. */
export function WaitingButton({ count, onOpen }) {
  if (count === 0) return null;
  return (
    <button type="button" onClick={onOpen} aria-label={`${count} waiting to be sent`}
            style={{ height: 36, padding: '0 12px', borderRadius: 999, cursor: 'pointer', fontSize: 13, fontWeight: 700, whiteSpace: 'nowrap',
                     border: '1px solid var(--heading)', background: 'var(--heading-bg)', color: 'var(--heading-text)' }}>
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
          <li key={body.id} style={{ padding: '11px 0', borderTop: i === 0 ? 'none' : LINE }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 14, fontWeight: 600, overflowWrap: 'anywhere' }}>{name}</div>
                <div style={{ fontSize: 13, color: MUTED }}>{fmtDayShort(body.date)}{name === body.category ? '' : ` · ${body.category}`}</div>
              </div>
              <span style={{ fontSize: 14, fontWeight: 600, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>{fmtMoney(body.amount)}</span>
              {asking !== body.id && (
                <button type="button" aria-label={`Remove ${name}`} style={btn} onClick={() => setAsking(body.id)}>Remove</button>
              )}
            </div>
            {asking === body.id && (
              <div role="alertdialog" aria-label={`Remove ${name}?`} style={{ display: 'flex', alignItems: 'center', gap: 8, marginTop: 8, flexWrap: 'wrap' }}>
                <span style={{ fontSize: 14, flex: '1 1 140px' }}>Remove it for good?</span>
                <button type="button" style={{ ...dangerButton, ...small }}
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
    <section aria-label="Connection" style={{ ...card, padding: '20px 18px', maxWidth: 520, margin: '0 auto' }}>
      <h2 style={heading}>{trying ? 'Reaching your Mac…' : "Can't reach your Mac"}</h2>
      <p style={{ margin: '8px 0 0', fontSize: 14, lineHeight: 1.5, color: 'var(--text)' }}>
        {canAdd
          ? `You can still add expenses. They stay on ${placeName(mobile)} and are sent the next time you open the app and your Mac is awake.`
          : 'Your figures are on it. Wake it up, then try again.'}
      </p>
      <div style={{ display: 'flex', gap: 10, marginTop: 16, flexWrap: 'wrap' }}>
        {canAdd && (
          <button type="button" onClick={onAdd}
                  style={{ ...mainButton, padding: '11px 18px' }}>+ Add expense</button>
        )}
        {!trying && <button type="button" onClick={retry} style={{ ...plainButton, padding: '11px 18px' }}>Try again</button>}
      </div>
      {items.length > 0 && (
        <div style={{ marginTop: 20 }}>
          <h3 style={{ margin: '0 0 4px', fontSize: 14, fontWeight: 700, color: MUTED }}>{items.length} waiting on {placeName(mobile)}</h3>
          <WaitingList items={items} onRemove={onRemove} />
        </div>
      )}
    </section>
  );
}
