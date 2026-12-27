import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fakeMac } from '../testing/fakeMac.js';
import { createTransaction } from '../api/entry.js';
import { keepWaiting, removeWaiting, sendWaiting, waiting } from './outbox.js';

const expense = (id, amount = 37, date = '2026-12-05') => ({ id, amount, date, txnType: 'expense', category: 'Eat Out/Order' });
const ids = () => waiting().map((e) => e.body.id);

describe('expenses waiting on the phone', () => {
  let mac;
  beforeEach(() => {
    window.localStorage.clear();
    vi.stubEnv('VITE_HOME', '1');
    mac = fakeMac();
    global.fetch = mac.fetch;
  });
  afterEach(() => { vi.unstubAllEnvs(); vi.useRealTimers(); });

  it.each(['asleep', 'down'])("the Mac is %s: it can't be reached", async (mode) => {
    mac.mode = mode;
    await expect(createTransaction(expense('a'))).rejects.toMatchObject({ unreachable: true, message: "Can't reach your Mac. Is it awake?" });
  });

  it('five seconds without an answer count as not reached', async () => {
    vi.useFakeTimers();
    mac.mode = 'silent';
    const attempt = expect(createTransaction(expense('a'))).rejects.toMatchObject({ unreachable: true });
    await vi.advanceTimersByTimeAsync(5000);
    await attempt;
  });

  it.each([401, 409, 422, 500])('an answer of %s is an answer', async (status) => {
    mac.mode = status;
    const err = await createTransaction(expense('a')).catch((e) => e);
    expect(err.status).toBe(status);
    expect(err.unreachable).toBeUndefined();
  });

  it('they arrive in order, once each, on the day they were logged', async () => {
    keepWaiting(expense('a', 37, '2026-12-05'), 'a');
    keepWaiting(expense('b', 120, '2026-12-06'), 'b');
    mac.mode = 'asleep';
    expect(await sendWaiting()).toBe(0);
    expect(ids()).toEqual(['a', 'b']);

    mac.mode = null;
    expect(await sendWaiting()).toBe(2);
    expect(waiting()).toEqual([]);
    expect([...mac.entries.values()].map((e) => [e.id, e.date])).toEqual([['a', '2026-12-05'], ['b', '2026-12-06']]);
    expect(await sendWaiting()).toBe(0);
    expect(mac.posts).toBe(2);
  });

  it('one whose reply was lost is still one entry', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a'), 'a');
    expect(await sendWaiting()).toBe(0);
    expect(ids()).toEqual(['a']);
    mac.mode = null;
    expect(await sendWaiting()).toBe(1);
    expect(mac.entries.size).toBe(1);
  });

  it('two sends at the same moment are one', async () => {
    keepWaiting(expense('a'), 'a');
    expect(await Promise.all([sendWaiting(), sendWaiting()])).toEqual([1, 1]);
    expect(mac.posts).toBe(1);
  });

  it('signed out in between: everything stays, without a complaint', async () => {
    keepWaiting(expense('a'), 'a');
    keepWaiting(expense('b'), 'b');
    mac.mode = 401;
    expect(await sendWaiting()).toBe(0);
    expect(waiting().map((e) => e.problem)).toEqual([undefined, undefined]);
    mac.mode = null;
    expect(await sendWaiting()).toBe(2);
  });

  it('a refused one stays with its reason, and the ones behind it still go', async () => {
    keepWaiting(expense('a'), 'a');
    keepWaiting(expense('b', 120), 'b');
    const real = mac.fetch;
    global.fetch = (url, opts) => {
      mac.mode = opts.method === 'POST' && JSON.parse(opts.body).id === 'a' ? 422 : null;
      return real(url, opts);
    };
    expect(await sendWaiting()).toBe(1);
    expect(waiting()).toEqual([{ body: expense('a'), what: 'a', problem: 'refused: 422' }]);

    global.fetch = real;                                   // the reason passed, such as a clock set wrong
    mac.mode = null;
    expect(await sendWaiting()).toBe(1);
    expect(waiting()).toEqual([]);
  });

  it('one that had arrived and was changed on the Mac since is left as it is there', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a', 37), 'a');
    await sendWaiting();
    mac.mode = null;
    mac.entries.get('a').amount = 40;
    expect(await sendWaiting()).toBe(1);
    expect(waiting()).toEqual([]);
    expect(mac.entries.get('a').amount).toBe(40);
  });

  it('removing one that never arrived sends nothing', async () => {
    keepWaiting(expense('a'), 'a');
    removeWaiting('a');
    expect(await sendWaiting()).toBe(0);
    expect(mac.posts).toBe(0);
    const asked = mac.fetch.mock.calls.length;
    await sendWaiting();
    expect(mac.fetch.mock.calls.length).toBe(asked);      // settled: it isn't looked up again
  });

  it('removing one that had arrived after all deletes it on the Mac', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a'), 'a');
    await sendWaiting();
    removeWaiting('a');
    mac.mode = 'asleep';
    await sendWaiting();                                  // not yet: the Mac is asleep
    expect(mac.entries.size).toBe(1);
    mac.mode = null;
    await sendWaiting();
    expect(mac.entries.size).toBe(0);
  });

  it('removing one while it is being sent deletes it too', async () => {
    keepWaiting(expense('a'), 'a');
    const sent = sendWaiting();
    removeWaiting('a');
    await sent;
    expect(mac.entries.size).toBe(0);
    expect(waiting()).toEqual([]);
  });

  it.each([401, 403, 500])('one answered with %s while still signed in stays with a reason, and the ones behind it go', async (status) => {
    keepWaiting(expense('a'), 'a');
    keepWaiting(expense('b', 120), 'b');
    mac.refuse.a = status;
    expect(await sendWaiting()).toBe(1);
    expect(waiting().map((e) => [e.body.id, e.problem])).toEqual([['a', `refused: ${status}`]]);
    expect([...mac.entries.keys()]).toEqual(['b']);
  });

  it('a refusal that passes at once, like a renewed token, is no problem', async () => {
    keepWaiting(expense('a'), 'a');
    mac.refuse.a = 403;
    const real = mac.fetch;
    global.fetch = (url, opts) => real(url, opts).finally(() => { delete mac.refuse.a; });
    expect(await sendWaiting()).toBe(1);
    expect(waiting()).toEqual([]);
  });

  it('a delete that never answers does not hold up what is added later', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a'), 'a');
    await sendWaiting();
    mac.mode = null;
    removeWaiting('a');
    vi.useFakeTimers();
    global.fetch = (url, opts) => {
      mac.mode = String(url).endsWith('/delete') ? 'silent' : null;
      return mac.fetch(url, opts);
    };
    let settled = false;
    sendWaiting().then(() => { settled = true; });
    await vi.advanceTimersByTimeAsync(15000);
    expect(settled).toBe(true);

    global.fetch = mac.fetch;
    mac.mode = null;
    keepWaiting(expense('b', 120), 'b');
    expect(await sendWaiting()).toBe(1);
    expect([...mac.entries.keys()]).toEqual(['b']);
  });

  it('removing one that was corrected on the Mac since leaves the corrected one', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a', 37), 'a');
    await sendWaiting();
    mac.mode = null;
    Object.assign(mac.entries.get('a'), { amount: 40, version: 1 });
    removeWaiting('a');
    await sendWaiting();
    expect(mac.entries.get('a')?.amount).toBe(40);
    const asked = mac.fetch.mock.calls.length;
    await sendWaiting();
    expect(mac.fetch.mock.calls.length).toBe(asked);      // settled
  });

  it('one that had arrived and was deleted on the Mac since does not come back', async () => {
    mac.mode = 'lost';
    keepWaiting(expense('a'), 'a');
    await sendWaiting();
    mac.mode = null;
    mac.entries.delete('a');
    mac.deleted.add('a');
    expect(await sendWaiting()).toBe(0);                   // nothing was added just now
    expect(waiting()).toEqual([]);
    expect(mac.entries.size).toBe(0);
  });

  it("never says it's kept when the phone can't store it", () => {
    // All of it: jsdom's own storage, which Node 22 leaves in place, can't have one method replaced.
    vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => { throw new Error('full'); } });
    expect(() => keepWaiting(expense('a'), 'a')).toThrow('full');
    vi.unstubAllGlobals();
    expect(() => keepWaiting(expense(undefined), 'a')).toThrow();
  });
});
