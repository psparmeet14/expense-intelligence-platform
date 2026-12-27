import { isHome } from './home.js';
import { typedIn } from './typed.js';

/**
 * Keeps the app's pages on the device so it opens without the Mac, and picks up a new version
 * (Phase 13.4 part B). A new one is fetched in the background and shown the next time the app is
 * opened, or on coming back to it with nothing open and nothing half typed.
 */
export function keepPages() {
  if (!isHome() || !('serviceWorker' in navigator)) return;
  const hadPages = navigator.serviceWorker.controller != null;
  let newer = false;
  navigator.serviceWorker.addEventListener('controllerchange', () => { newer = hadPages; });
  navigator.serviceWorker.register('/sw.js').then((registration) => {
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState !== 'visible') return;
      if (newer && !document.querySelector('[role="dialog"]') && !typedIn(document.body)) window.location.reload();
      else registration.update().catch(() => {});       // the Mac is asleep: next time
    });
  }).catch(() => {});                                    // then it opens only while the Mac is awake
}
