/**
 * The app's one card, box, button and tag (Phase 14). Spread one and add what a place needs. Colours are the
 * names in theme.css, and text comes in seven sizes: 12, 13, 14, 16, 18, 22 and 32. ui.test.js checks both.
 */
export const MUTED = 'var(--muted)';
export const RED = 'var(--over)';
export const AMBER = 'var(--heading-text)';
export const GREEN = 'var(--left-text)';
export const LINE = '1px solid var(--line)';

export const card = { background: 'var(--card)', border: LINE, borderRadius: 12, padding: '16px 18px', boxSizing: 'border-box' };
export const heading = { margin: 0, fontSize: 18, fontWeight: 700, letterSpacing: '-0.01em' };
export const caption = { fontSize: 12, fontWeight: 600, letterSpacing: '.06em', textTransform: 'uppercase', color: MUTED };

/** A box you type in or choose from. */
export const field = {
  width: '100%', boxSizing: 'border-box', padding: '9px 10px', borderRadius: 8, border: '1px solid var(--edge)',
  background: 'var(--card)', color: 'var(--text)', fontSize: 14,
};
export const fieldLabel = { display: 'block', fontSize: 13, fontWeight: 600, color: MUTED, marginBottom: 5 };

const button = { padding: '9px 16px', borderRadius: 9, border: '1px solid transparent', fontSize: 14, fontWeight: 600, cursor: 'pointer', whiteSpace: 'nowrap' };
/** The one thing to press. */
export const mainButton = { ...button, background: 'var(--button)', color: 'var(--button-text)' };
export const plainButton = { ...button, border: '1px solid var(--edge)', background: 'var(--card)', color: 'var(--text)' };
/** Deletes for good. */
export const dangerButton = { ...button, background: 'var(--over)', color: 'var(--danger-text)' };
/** Added to a button inside a line. */
export const small = { padding: '6px 12px', fontSize: 13 };
/** Added to a button that can't be pressed now. */
export const off = { opacity: 0.5, cursor: 'default' };
export const linkButton = { padding: 0, border: 'none', background: 'none', cursor: 'pointer', fontSize: 14, fontWeight: 600, color: 'var(--link)', textAlign: 'left' };

const TAG = { display: 'inline-block', fontSize: 12, fontWeight: 600, padding: '1px 8px', borderRadius: 999, whiteSpace: 'nowrap' };
/** kind: over · heading · left · invested · picked · aside, or none for grey. */
export const tag = (kind) => ({ ...TAG, background: kind ? `var(--${kind}-bg)` : 'var(--track)', color: kind ? `var(--${kind}-text)` : 'var(--text)' });

/** Where something is still loading. */
export const shimmer = {
  borderRadius: 8, background: 'linear-gradient(90deg, var(--track) 25%, var(--hover) 37%, var(--track) 63%)',
  backgroundSize: '900px 100%', animation: 'shimmer 1.4s infinite linear',
};
