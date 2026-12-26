import { useEffect } from 'react';
import AddTransaction from './AddTransaction.jsx';

/**
 * The add form as a sheet over the current tab (Phase 13.2): from the bottom on a phone, a
 * centred dialog on desktop. Escape, the close button or the backdrop close it; a save closes it
 * too and hands the "Added ₹X · Category" note to the shell.
 */
export default function AddSheet({ mobile, onClose, onCreated }) {
  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') onClose(); };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div onClick={(e) => { if (e.target === e.currentTarget) onClose(); }}
         style={{ position: 'fixed', inset: 0, zIndex: 60, background: 'oklch(0.2 0.01 260 / 0.32)',
                  display: 'flex', alignItems: mobile ? 'flex-end' : 'center', justifyContent: 'center' }}>
      <div role="dialog" aria-modal="true" aria-label="Add expense"
           style={{ background: 'oklch(0.985 0.003 255)', width: mobile ? '100%' : 'min(620px, 92vw)',
                    maxHeight: mobile ? '92vh' : '88vh', overflowY: 'auto', boxSizing: 'border-box',
                    borderRadius: mobile ? '16px 16px 0 0' : 14,
                    padding: mobile ? '14px 14px calc(18px + env(safe-area-inset-bottom))' : '18px 22px 22px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700 }}>Add expense</h2>
          <button type="button" onClick={onClose} aria-label="Close"
                  style={{ width: 34, height: 34, borderRadius: 9, border: '1px solid oklch(0.88 0.006 260)', background: '#fff',
                           cursor: 'pointer', fontSize: 18, lineHeight: 1, color: 'oklch(0.4 0.015 260)' }}>×</button>
        </div>
        <AddTransaction onCreated={onCreated} />
      </div>
    </div>
  );
}
