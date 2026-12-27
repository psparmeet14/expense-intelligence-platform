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

  it("never says it's kept when the phone can't store it", () => {
    vi.spyOn(window.localStorage, 'setItem').mockImplementation(() => { throw new Error('full'); });
    expect(() => keepWaiting(expense('a'), 'a')).toThrow('full');
    vi.restoreAllMocks();
    expect(() => keepWaiting(expense(undefined), 'a')).toThrow();
  });
});
