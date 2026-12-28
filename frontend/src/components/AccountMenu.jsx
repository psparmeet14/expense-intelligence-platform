import { useEffect, useRef, useState } from 'react';
import { LOOKS, chooseLook, useLook } from '../lib/look.js';
import { LINE, MUTED, caption } from '../lib/ui.js';

const item = { width: '100%', display: 'flex', alignItems: 'center', gap: 8, textAlign: 'left', padding: '8px 10px', borderRadius: 7, border: 'none',
               background: 'none', cursor: 'pointer', fontSize: 14, fontWeight: 600 };

/**
 * Who you're logged in as, Look (Phase 14), and Log out (Phase 13.2: one menu instead of a badge and a
 * button). Where there's no sign-in, as in development, `onLogout` is left out and only Look is there.
 */
export default function AccountMenu({ username, readOnly, onLogout }) {
  const [open, setOpen] = useState(false);
  const look = useLook();
  const ref = useRef(null);

  useEffect(() => {
    if (!open) return undefined;
    const onKey = (e) => { if (e.key === 'Escape') setOpen(false); };
    const onClick = (e) => { if (ref.current && !ref.current.contains(e.target)) setOpen(false); };
    document.addEventListener('keydown', onKey);
    document.addEventListener('mousedown', onClick);
    return () => { document.removeEventListener('keydown', onKey); document.removeEventListener('mousedown', onClick); };
  }, [open]);

  const name = readOnly ? 'demo · read-only' : username;
  return (
    <div ref={ref} style={{ position: 'relative' }}>
      <button type="button" aria-haspopup="menu" aria-expanded={open} aria-label={onLogout ? `Account: ${name}` : 'Look'}
              onClick={() => setOpen((o) => !o)}
              style={{ height: 36, minWidth: 36, padding: '0 10px', borderRadius: 999, cursor: 'pointer', fontSize: 13, fontWeight: 600,
                       border: `1px solid var(${readOnly ? '--heading' : '--edge'})`,
                       background: readOnly ? 'var(--heading-bg)' : 'var(--card)', color: readOnly ? 'var(--heading-text)' : 'var(--text)' }}>
        {readOnly ? 'demo' : (username || '?').slice(0, 1).toUpperCase()}
      </button>
      {open && (
        <div role="menu" style={{ position: 'absolute', right: 0, top: 46, zIndex: 40, width: 230, background: 'var(--card)', border: LINE,
                                  borderRadius: 10, padding: 6, boxShadow: '0 8px 24px var(--shadow)' }}>
          {onLogout && (
            <div style={{ padding: '8px 10px', fontSize: 13, color: MUTED, borderBottom: LINE, marginBottom: 6 }}>
              Logged in as <strong style={{ color: 'var(--text)' }}>{name}</strong>
            </div>
          )}
          <div role="group" aria-label="Look">
            <div style={{ ...caption, padding: '6px 10px 4px' }}>Look</div>
            {LOOKS.map((l) => {
              const on = l.id === look;
              return (
                <button key={l.id} type="button" role="menuitemradio" aria-checked={on} onClick={() => chooseLook(l.id)}
                        style={{ ...item, ...(on ? { background: 'var(--picked-bg)', color: 'var(--picked-text)' } : null) }}>
                  <span aria-hidden="true" style={{ width: 14 }}>{on ? '✓' : ''}</span>
                  <span>{l.label}{l.hint && <span style={{ display: 'block', fontSize: 12, fontWeight: 500, color: on ? 'inherit' : MUTED }}>{l.hint}</span>}</span>
                </button>
              );
            })}
          </div>
          {onLogout && (
            <div style={{ borderTop: LINE, marginTop: 6, paddingTop: 6 }}>
              <button type="button" role="menuitem" onClick={() => { setOpen(false); onLogout(); }} style={item}>Log out</button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
