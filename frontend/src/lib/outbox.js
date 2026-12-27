import { useMemo, useSyncExternalStore } from 'react';
import { createTransaction, deleteEntry, getEntry } from '../api/entry.js';
import { readStored } from './home.js';

/**
 * Expenses kept on this device until the Mac can be reached (Phase 13.4 part B). Each carries the id
 * the form gave it, so sending one twice adds it once. Kept in localStorage: what's here is the only
 * copy until it's sent, so nothing leaves the list except by arriving or by the owner's own Remove.
 */
const WAITING = 'eip.waiting';   // [{ body, what, problem? }], oldest first; `body` is what the form sends
const REMOVED = 'eip.removed';   // ids removed here that may have reached the Mac after all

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
  store(REMOVED, [...removed().filter((r) => r !== id), id]);
  store(WAITING, waiting().filter((e) => e.body.id !== id));
}

let sending = null;

/** Sends what's waiting, oldest first; resolves to how many arrived. Calls while it's busy share its answer. */
export function sendWaiting() {
  sending ??= sendAll().finally(() => { sending = null; });
  return sending;
}

// Nothing more can be sent now: the Mac is out of reach, or wants a sign-in first.
const mustStop = (err) => err.unreachable || err.status === 401 || err.status === 403;

async function sendAll() {
  let arrived = 0;
  const tried = new Set();
  try {
    for (;;) {
      const gone = removed().find((id) => !tried.has(`removed ${id}`));
      const next = waiting().find((e) => !tried.has(e.body.id));
      if (gone) {
        tried.add(`removed ${gone}`);
        if (await takeBack(gone)) store(REMOVED, removed().filter((id) => id !== gone));
      } else if (next) {
        tried.add(next.body.id);
        const problem = await deliver(next.body);
        if (problem === null) {
          arrived += 1;
          store(WAITING, waiting().filter((e) => e.body.id !== next.body.id));
        } else {
          store(WAITING, waiting().map((e) => (e.body.id === next.body.id ? { ...e, problem } : e)));
        }
      } else {
        return arrived;
      }
    }
  } catch (err) {
    if (!mustStop(err)) throw err;
    return arrived;
  }
}

/** Null once the Mac has it, else why it was refused. It's tried again next time: some reasons pass. */
async function deliver(body) {
  try {
    await createTransaction(body);
    return null;
  } catch (err) {
    if (mustStop(err)) throw err;
    // It got there before, and was changed on the Mac since: that one counts.
    if (err.status === 409 && await onTheMac(body.id)) return null;
    return err.message;
  }
}

async function onTheMac(id) {
  try {
    return await getEntry(id);
  } catch (err) {
    if (mustStop(err)) throw err;
    return null;
  }
}

/** True once the Mac doesn't have it (any more). */
async function takeBack(id) {
  try {
    const { version } = await getEntry(id);
    await deleteEntry(id, version);
    return true;
  } catch (err) {
    if (mustStop(err)) throw err;
    return err.status === 404;
  }
}
