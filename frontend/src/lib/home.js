/**
 * The copy the owner uses every day, on the Mac and the phone (Phase 13.4 part B), is built with
 * VITE_HOME=1. Only there can the server be asleep, so only there do entries wait on the phone.
 * The demo and development builds behave as before.
 */
export const isHome = () => import.meta.env.VITE_HOME === '1';

/** How long to wait for the Mac before going on without it. */
export const REACH_MS = 5000;
/** Everything else gets longer: some figures take the server a moment. */
export const ANSWER_MS = 10000;
/** Told to the window when the Mac didn't answer something, so the app can check on it. */
export const UNREACHED = 'eip:unreached';
/** The same when it answered that nobody is signed in. */
export const SIGNED_OUT = 'eip:signed-out';

/** localStorage can throw (private mode, blocked site data): reading then finds nothing. */
export function readStored(key, otherwise) {
  try { return JSON.parse(window.localStorage.getItem(key)) ?? otherwise; } catch { return otherwise; }
}
