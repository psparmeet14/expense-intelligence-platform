import { LINE, MUTED, card, heading, plainButton, small } from '../lib/ui.js';

/**
 * One list on Plan (Phase 14): its values, with one Edit that opens the form in its place. `onEdit` is left
 * out for the demo. `back`: the form was open just before, so Edit takes the focus the form's buttons had,
 * and a long form that closes leaves you at its card.
 */
export default function PlanCard({ title, onEdit, back, msg, children }) {
  return (
    <section aria-label={title} style={card}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, minHeight: 32, marginBottom: 6 }}>
        <h2 style={heading}>{title}</h2>
        {onEdit && <button type="button" autoFocus={back} onClick={onEdit} aria-label={`Edit ${title.toLowerCase()}`} style={{ ...plainButton, ...small }}>Edit</button>}
      </div>
      <dl style={{ margin: 0 }}>{children}</dl>
      {msg && <div style={{ fontSize: 13, fontWeight: 600, color: 'var(--left-text)', marginTop: 6 }}>{msg}</div>}
    </section>
  );
}

/** A name and its value, with a note under the name. `total` is the list's last line. */
export function PlanRow({ name, note, value, total = false }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 16, padding: '9px 0', borderTop: LINE,
                  fontSize: 14, fontWeight: total ? 700 : 400 }}>
      <dt>{name}{note && <div style={{ fontSize: 13, marginTop: 1 }}>{note}</div>}</dt>
      <dd style={{ margin: 0, whiteSpace: 'nowrap', fontWeight: total ? 700 : 600, fontVariantNumeric: 'tabular-nums' }}>
        {value ?? <span style={{ fontWeight: 400, color: MUTED }}>Not set</span>}
      </dd>
    </div>
  );
}
