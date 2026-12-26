import { useEffect, useRef, useState } from 'react';

/** Who you're logged in as, and Log out (Phase 13.2: one menu instead of a badge and a button). */
export default function AccountMenu({ username, readOnly, onLogout }) {
  const [open, setOpen] = useState(false);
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
      <button type="button" aria-haspopup="menu" aria-expanded={open} aria-label={`Account: ${name}`}
              onClick={() => setOpen((o) => !o)}
              style={{ height: 36, minWidth: 36, padding: '0 10px', borderRadius: 999, cursor: 'pointer', fontSize: 12.5, fontWeight: 600,
                       border: '1px solid ' + (readOnly ? 'oklch(0.88 0.05 85)' : 'oklch(0.88 0.006 260)'),
                       background: readOnly ? 'oklch(0.95 0.03 85)' : '#fff',
                       color: readOnly ? 'oklch(0.45 0.1 85)' : 'oklch(0.4 0.015 260)' }}>
        {readOnly ? 'demo' : (username || '?').slice(0, 1).toUpperCase()}
      </button>
      {open && (
        <div role="menu" style={{ position: 'absolute', right: 0, top: 42, zIndex: 40, minWidth: 200, background: '#fff',
                                  border: '1px solid oklch(0.9 0.006 260)', borderRadius: 10, padding: 6,
                                  boxShadow: '0 8px 24px oklch(0.2 0.02 260 / 0.14)' }}>
          <div style={{ padding: '8px 10px', fontSize: 12.5, color: 'oklch(0.52 0.012 260)' }}>
            Logged in as <strong style={{ color: 'oklch(0.3 0.012 260)' }}>{name}</strong>
          </div>
          <button type="button" role="menuitem" onClick={() => { setOpen(false); onLogout(); }}
                  style={{ width: '100%', textAlign: 'left', padding: '8px 10px', borderRadius: 7, border: 'none',
                           background: 'none', cursor: 'pointer', fontSize: 13.5, fontWeight: 600, color: 'oklch(0.3 0.012 260)' }}>
            Log out
          </button>
        </div>
      )}
    </div>
  );
}
