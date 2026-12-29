import { useSyncExternalStore } from 'react';

/**
 * The look of the app (Phase 14): which set of colours in theme.css is on, as `data-look` on the page.
 * Remembered on this device, like Hide salary. index.html does the same before anything is drawn, so
 * opening the app never flashes another look; look.test.jsx checks that the two agree.
 */
export const LOOKS = [
  { id: 'classic', label: 'Classic' },
  { id: 'sky', label: 'Sky blue' },
  { id: 'dark', label: 'Dark' },
  { id: 'auto', label: 'Automatic', hint: 'Dark when your device is' },
];
export const KEY = 'eip.look';
const DARK = '(prefers-color-scheme: dark)';

const known = (id) => (LOOKS.some((l) => l.id === id) ? id : 'classic');
// localStorage can throw (private mode, blocked site data) — then the choice lasts until the app is closed.
function read() {
  try { return known(window.localStorage.getItem(KEY)); } catch { return 'classic'; }
}

let chosen = 'classic';
const listeners = new Set();
const device = () => window.matchMedia?.(DARK);         // jsdom has none

function apply() {
  const root = document.documentElement;
  root.dataset.look = chosen === 'auto' ? (device()?.matches ? 'dark' : 'sky') : chosen;
  // The phone's status bar follows the page.
  const page = getComputedStyle(root).getPropertyValue('--page').trim();
  if (page) document.querySelector('meta[name="theme-color"]')?.setAttribute('content', page);
}

/** Once, when the app starts. */
export function startLook() {
  chosen = read();
  apply();
  device()?.addEventListener('change', apply);
}

export function chooseLook(id) {
  chosen = known(id);
  try { window.localStorage.setItem(KEY, chosen); } catch { /* until the app is closed */ }
  apply();
  listeners.forEach((tell) => tell());
}

const subscribe = (tell) => { listeners.add(tell); return () => listeners.delete(tell); };
export const useLook = () => useSyncExternalStore(subscribe, () => chosen);
