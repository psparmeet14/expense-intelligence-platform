import { TABS } from '../lib/useTab.js';

/**
 * Phase 13.2 navigation: the four tabs (a bar fixed to the bottom on a phone, buttons in the
 * header on desktop), the round add button raised in the middle of the phone bar (so it never
 * covers the page), and the hide-salary eye.
 */

const INK = 'oklch(0.28 0.02 260)';
const MUTED = 'oklch(0.55 0.012 260)';
export const TAB_BAR_HEIGHT = 60;   // px, plus the home-indicator inset

const ICON = {
  home: <path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z" />,
  activity: <path d="M4 6h16M4 12h16M4 18h10" />,
  plan: <><circle cx="12" cy="12" r="8.5" /><circle cx="12" cy="12" r="4" /><circle cx="12" cy="12" r="0.6" /></>,
  insights: <path d="M4 20V11M10 20V4M16 20v-6M21 20H3" />,
};

function Icon({ name }) {
  return (
    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8"
         strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      {ICON[name]}
    </svg>
  );
}

/**
 * Phone: the tab bar fixed to the bottom, clear of the iPhone home indicator. With `onAdd` (not
 * in the read-only demo) the round + sits raised in its middle.
 */
export function TabBar({ tab, onChange, onAdd }) {
  const tabButton = (t) => {
    const active = t.id === tab;
    return (
      <button key={t.id} type="button" onClick={() => onChange(t.id)} aria-current={active ? 'page' : undefined}
              style={{ height: TAB_BAR_HEIGHT, border: 'none', background: 'none', cursor: 'pointer',
                       display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 3,
                       color: active ? INK : MUTED, fontSize: 11.5, fontWeight: active ? 700 : 600 }}>
        <Icon name={t.id} />
        {t.label}
      </button>
    );
  };
  const half = TABS.length / 2;
  return (
    <nav aria-label="Main"
         style={{ position: 'fixed', left: 0, right: 0, bottom: 0, zIndex: 30, background: '#fff',
                  borderTop: '1px solid oklch(0.92 0.004 260)', paddingBottom: 'env(safe-area-inset-bottom)',
                  display: 'grid', gridTemplateColumns: `repeat(${TABS.length + (onAdd ? 1 : 0)}, 1fr)` }}>
      {TABS.slice(0, half).map(tabButton)}
      {onAdd && (
        <div style={{ display: 'flex', justifyContent: 'center' }}>
          <button type="button" onClick={onAdd} aria-label="Add expense" title="Add expense"
                  style={{ width: 54, height: 54, marginTop: -16, borderRadius: '50%', border: '4px solid #fff', cursor: 'pointer',
                           background: INK, color: '#fff', boxShadow: '0 3px 10px oklch(0.2 0.02 260 / 0.25)',
                           display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" aria-hidden="true">
              <path d="M12 5v14M5 12h14" />
            </svg>
          </button>
        </div>
      )}
      {TABS.slice(half).map(tabButton)}
    </nav>
  );
}

/** Desktop: the same four tabs as header buttons. */
export function DesktopTabs({ tab, onChange }) {
  return (
    <nav aria-label="Main" style={{ display: 'flex', gap: 4 }}>
      {TABS.map((t) => {
        const active = t.id === tab;
        return (
          <button key={t.id} type="button" onClick={() => onChange(t.id)} aria-current={active ? 'page' : undefined}
                  style={{ padding: '7px 14px', borderRadius: 9, fontSize: 14, fontWeight: 600, cursor: 'pointer',
                           border: 'none', background: active ? INK : 'transparent', color: active ? '#fff' : 'oklch(0.4 0.015 260)' }}>
            {t.label}
          </button>
        );
      })}
    </nav>
  );
}

/** Hide salary (Phase 12) as an eye: masks every salary-derived figure on every tab. */
export function EyeButton({ hidden, onToggle }) {
  const text = hidden ? 'Show salary figures' : 'Hide salary figures';
  return (
    <button type="button" onClick={onToggle} aria-pressed={hidden} aria-label={text} title={text}
            style={{ width: 36, height: 36, borderRadius: 9, cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center',
                     border: '1px solid ' + (hidden ? 'oklch(0.85 0.06 85)' : 'oklch(0.88 0.006 260)'),
                     background: hidden ? 'oklch(0.96 0.03 85)' : '#fff', color: hidden ? 'oklch(0.45 0.1 85)' : 'oklch(0.4 0.015 260)' }}>
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8"
           strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
        <circle cx="12" cy="12" r="3" />
        {hidden && <path d="M4 4l16 16" />}
      </svg>
    </button>
  );
}
