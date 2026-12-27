import { useMemo, useSyncExternalStore } from 'react';
import { fetchMe } from '../api/auth.js';
import { createTransaction, deleteEntry, getEntry } from '../api/entry.js';
import { readStored } from './home.js';

/**
 * Expenses kept on this device until the Mac can be reached (Phase 13.4 part B). Each carries the id
 * the form gave it, so sending one twice adds it once. Kept in localStorage: what's here is the only
 * copy until it's sent, so nothing leaves the list except by arriving or by the owner's own Remove.
 */
const WAITING = 'eip.waiting';   // [{ body, what, problem? }], oldest first; `body` is what the form sends
const REMOVED = 'eip.removed';   // [body] of those removed here, which may have reached the Mac after all

const listeners = new Set();
function store(key, list) {
  window.localStorage.setItem(key, JSON.stringify(list));
  listeners.forEach((tell) => tell());
}
function subscribe(tell) {
  listeners.add(tell);
  window.addEventListener('storage', tell);   // another window of the app
  return () => { listeners.delete(tell); window.removeEventListener('storage', tell); };
}

export const waiting = () => readStored(WAITING, []);
const removed = () => readStored(REMOVED, []);

/** What's waiting, kept up to date. */
export function useWaiting() {
  const text = useSyncExternalStore(subscribe, () => {
    try { return window.localStorage.getItem(WAITING) ?? '[]'; } catch { return '[]'; }
  });
  return useMemo(() => JSON.parse(text), [text]);
}

/** Keeps an expense here. Throws when it can't, so the form never says it's saved when it isn't. */
export function keepWaiting(body, what) {
  if (!body.id) throw new Error('This entry has no id.');
  store(WAITING, [...waiting().filter((e) => e.body.id !== body.id), { body, what }]);
  // Ask the phone not to clear it when space runs low. It may say no; the count stays on screen.
  navigator.storage?.persist?.().catch(() => {});
}

/** The owner doesn't want it: it goes from here now, and from the Mac at the next contact if it got there. */
export function removeWaiting(id) {
  const entry = waiting().find((e) => e.body.id === id);
  if (!entry) return;
  store(REMOVED, [...removed().filter((b) => b.id !== id), entry.body]);
  store(WAITING, waiting().filter((e) => e.body.id !== id));
}

let sending = null;

/** Sends what's waiting, oldest first; resolves to how many arrived. Calls while it's busy share its answer. */
export function sendWaiting() {
  sending ??= sendAll().finally(() => { sending = null; });
  return sending;
}

const refusedAccess = (err) => err.status === 401 || err.status === 403;

/**
 * Whether nothing more can be sent now: the Mac is out of reach, or wants a sign-in first. Being refused
 * while still signed in is about that one entry, and must not hold up the ones behind it.
 */
const mustStop = async (err) => err.unreachable || (refusedAccess(err) && !(await fetchMe()).authenticated);

async function sendAll() {
  let arrived = 0;
  const tried = new Set();
  try {
    for (;;) {
      const gone = removed().find((b) => !tried.has(`removed ${b.id}`));
      const next = waiting().find((e) => !tried.has(e.body.id));
      if (gone) {
        tried.add(`removed ${gone.id}`);
        if (await takeBack(gone)) store(REMOVED, removed().filter((b) => b.id !== gone.id));
      } else if (next) {
        tried.add(next.body.id);
        const { problem, added } = await deliver(next.body);
        if (!problem) {
          arrived += added;
          store(WAITING, waiting().filter((e) => e.body.id !== next.body.id));
        } else {
          store(WAITING, waiting().map((e) => (e.body.id === next.body.id ? { ...e, problem } : e)));
        }
      } else {
        return arrived;
      }
    }
  } catch (err) {
    if (!err.unreachable && !refusedAccess(err)) throw err;
    return arrived;
  }
}

/** `{ added }` once it needs no more sending, else `{ problem }`. It's tried again next time: some reasons pass. */
async function deliver(body, again = true) {
  try {
    await createTransaction(body);
    return { added: 1 };
  } catch (err) {
    if (await mustStop(err)) throw err;
    if (refusedAccess(err) && again) return deliver(body, false);   // asking who's signed in renewed the token
    // It got there before. Changed on the Mac since: that one counts. Deleted there: it stays deleted.
    if (err.status === 409 && await onTheMac(body.id)) return { added: 1 };
    if (err.status === 410) return { added: 0 };
    return { problem: err.message };
  }
}

async function onTheMac(id) {
  try {
    return await getEntry(id);
  } catch (err) {
    if (await mustStop(err)) throw err;
    return null;
  }
}

/** True once there's nothing left to take back: the Mac doesn't have it, or it was changed there since. */
async function takeBack(body) {
  try {
    await getEntry(body.id);                               // not there: nothing to do
    const { version } = await createTransaction(body);     // the saved one comes back only if it's still as sent
    await deleteEntry(body.id, version);
    return true;
  } catch (err) {
    if (await mustStop(err)) throw err;
    return [404, 409, 410].includes(err.status);
  }
}
