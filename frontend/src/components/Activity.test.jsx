import { describe, it, expect, vi, afterEach } from 'vitest';
import { useState } from 'react';
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import Activity from './Activity.jsx';
import { routeFetch } from '../testing/routeFetch.js';

const CAFE = 'Eat Out/Order → Cafe/Coffee';
const ref = (id) => ({ id, version: 2 });
const name = (label, ...ids) => ({ label, lastDate: '2026-12-04', lastAmount: 37, entries: ids.map(ref) });
const group = (category, subcategory, ...names) => ({ category, subcategory, needsChoice: subcategory === null,
  count: names.flatMap((n) => n.entries).length, names });

const GROUPS = [
  group('Eat Out/Order', 'Cafe/Coffee', name('mango lassi', 'a', 'b'), name('airport snack', 'c')),
  group('Transport', 'Ride-hailing', name('station drop', 'd')),
  group('Groceries', null, name('corner shop', 'e')),
];
const SPLIT = { txnId: 'f', version: 0, date: '2026-12-04', amount: 60, category: 'Groceries', description: 'two things',
  proposedItems: [{ label: 'one', amount: 30 }, { label: 'two', amount: 30 }] };

function api(groups, splits = [], over = {}) {
  return routeFetch({
    '/api/review/groups': groups,
    '/api/splits/queue': { items: splits },
    '/api/taxonomy': { 'Eat Out/Order': ['Cafe/Coffee', 'Restaurant'], Transport: ['Ride-hailing', 'Other'], Groceries: ['Supermarket', 'Other'] },
    '/api/ledger': { page: 0, size: 50, hasMore: false, count: 0, totalSpent: 0, totalInvested: 0, lines: [] },
    '/api/months': ['2026-12'],
    '/api/review/choose': { saved: 3, left: 0 },
    '/api/review/accept': { saved: 4, left: 0 },
    ...over,
  });
}

/** The page as the app holds it: something saved reads everything again. `next` is what the server lists then. */
function Page({ next, onNote, ...props }) {
  const [version, setVersion] = useState(0);
  return <Activity refreshKey={version} {...props} onChanged={(text) => { global.fetch = next; setVersion((v) => v + 1); onNote?.(text); }} />;
}
const sent = (fetch, path) => fetch.mock.calls.filter(([u]) => String(u).includes(path)).map(([, o]) => JSON.parse(o.body));
const open = async (words = /To review/) => fireEvent.click(await screen.findByRole('button', { name: words }));

describe('Activity', () => {
  afterEach(() => vi.restoreAllMocks());

  it('says what waits in one row, and opens in place', async () => {
    global.fetch = api(GROUPS, [SPLIT]);
    render(<Activity />);
    const row = await screen.findByRole('button', { name: /To review/ });
    await waitFor(() => expect(row.textContent).toMatch(/^To review · 3 groups, 1 split · optional/));
    expect(row.getAttribute('aria-expanded')).toBe('false');
    expect(screen.queryByRole('region', { name: CAFE })).toBeNull();

    fireEvent.click(row);
    expect(within(screen.getByRole('region', { name: CAFE })).getByText('3 entries')).toBeTruthy();
    expect(await screen.findByText(/Proposed line-item splits — 1/)).toBeTruthy();
  });

  it('has no row when nothing waits', async () => {
    global.fetch = api([]);
    render(<Activity />);
    await screen.findByText(/0 lines/);
    expect(screen.queryByText(/To review/)).toBeNull();
  });

  it('counts only what there is', async () => {
    global.fetch = api([GROUPS[1]]);
    const { unmount } = render(<Activity />);
    expect((await screen.findByRole('button', { name: /To review/ })).textContent).toMatch(/· 1 group · optional/);
    unmount();
    global.fetch = api([], [SPLIT]);
    render(<Activity />);
    expect((await screen.findByRole('button', { name: /To review/ })).textContent).toMatch(/· 1 split · optional/);
  });

  it('accepts a whole group in one tap, and it leaves the list', async () => {
    const before = api(GROUPS);
    global.fetch = before;
    const onNote = vi.fn();
    render(<Page next={api(GROUPS.slice(1))} onNote={onNote} />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: `Looks right: ${CAFE}` }));

    await waitFor(() => expect(screen.queryByRole('region', { name: CAFE })).toBeNull());
    expect(sent(before, '/api/review/choose')).toEqual([{ entries: [ref('a'), ref('b'), ref('c')], subcategory: 'Cafe/Coffee' }]);
    expect(onNote).toHaveBeenCalledWith('Saved 3 entries.');
    expect(screen.getByRole('button', { name: /To review/ }).textContent).toMatch(/2 groups/);
  });

  it('gives one name another subcategory, and the rest of the group stays where it was', async () => {
    const before = api(GROUPS, [], { '/api/review/choose': { saved: 2, left: 0 } });
    global.fetch = before;
    // One entry left, so the server now lists this group after Transport.
    const rest = group('Eat Out/Order', 'Cafe/Coffee', name('airport snack', 'c'));
    render(<Page next={api([GROUPS[1], rest, GROUPS[2]])} />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: `Show ${CAFE}` }));
    expect(screen.getByText('2 times, last on 4 Dec')).toBeTruthy();
    expect(screen.getByText('4 Dec · ₹37')).toBeTruthy();
    fireEvent.change(await screen.findByLabelText('Subcategory of mango lassi'), { target: { value: 'Restaurant' } });

    await waitFor(() => expect(screen.queryByText('Mango lassi')).toBeNull());
    expect(sent(before, '/api/review/choose')).toEqual([{ entries: [ref('a'), ref('b')], subcategory: 'Restaurant' }]);
    expect(screen.getByText('Airport snack')).toBeTruthy();         // still open
    const list = screen.getAllByRole('region').map((r) => r.getAttribute('aria-label')).filter((l) => l !== 'To review');
    expect(list[0]).toBe(CAFE);
  });

  it('changes a whole group, and says when an entry had changed meanwhile', async () => {
    const before = api(GROUPS, [], { '/api/review/choose': { saved: 2, left: 1 } });
    global.fetch = before;
    const onNote = vi.fn();
    render(<Page next={api(GROUPS.slice(1))} onNote={onNote} />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: `Show ${CAFE}` }));
    fireEvent.change(await screen.findByLabelText('Change all to'), { target: { value: 'Restaurant' } });

    await waitFor(() => expect(onNote).toHaveBeenCalledWith('Saved 2 entries. 1 had changed meanwhile and was left as it is.'));
    expect(sent(before, '/api/review/choose')).toEqual([{ entries: [ref('a'), ref('b'), ref('c')], subcategory: 'Restaurant' }]);
  });

  it('without a suggestion there is nothing to agree with, only something to choose', async () => {
    global.fetch = api([GROUPS[2]]);
    render(<Activity />);
    await open();
    expect(screen.queryByRole('button', { name: /Looks right/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /Accept all/ })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Show Groceries → no suggestion yet' }));
    expect((await screen.findByLabelText('Subcategory of corner shop')).value).toBe('');
  });

  it('accepts everything that has a suggestion, after one question', async () => {
    const before = api(GROUPS);
    global.fetch = before;
    const onNote = vi.fn();
    render(<Page next={api([GROUPS[2]])} onNote={onNote} />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: 'Accept all suggestions' }));
    expect(screen.getByRole('alertdialog').textContent).toMatch(/Accept 4 suggestions\? You can still change any of them in Activity\./);
    expect(sent(before, '/api/review/accept')).toEqual([]);

    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('alertdialog')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Accept all suggestions' }));
    fireEvent.click(screen.getByRole('button', { name: 'Accept them' }));

    await waitFor(() => expect(onNote).toHaveBeenCalledWith('Saved 4 entries.'));
    expect(sent(before, '/api/review/accept')).toEqual([{ entries: ['a', 'b', 'c', 'd'].map(ref) }]);
    await waitFor(() => expect(screen.getByRole('button', { name: /To review/ }).textContent).toMatch(/1 group ·/));
  });

  it('shows why it could not save, where it was tapped, and keeps the list', async () => {
    global.fetch = api(GROUPS, [], { '/api/review/choose': { status: 503, detail: "Can't reach your Mac. Is it awake?" } });
    render(<Activity />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: `Looks right: ${CAFE}` }));
    expect(await within(screen.getByRole('region', { name: CAFE })).findByRole('alert')).toBeTruthy();
    expect(screen.getByRole('button', { name: `Looks right: ${CAFE}` }).disabled).toBe(false);
    expect(screen.getAllByRole('button', { name: /^Looks right/ })).toHaveLength(2);
  });

  it('the row goes once the last split is decided', async () => {
    global.fetch = api([], [SPLIT]);
    render(<Page next={api([])} />);
    await open();
    fireEvent.click(await screen.findByRole('button', { name: 'Confirm split' }));
    await waitFor(() => expect(screen.queryByText(/To review/)).toBeNull());
  });

  it('a demo visitor sees the groups and their entries, and nothing to press', async () => {
    global.fetch = api(GROUPS);
    render(<Activity readOnly />);
    await open();
    fireEvent.click(screen.getByRole('button', { name: `Show ${CAFE}` }));
    expect(screen.getByText('Mango lassi')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Looks right|Accept/ })).toBeNull();
    expect(within(screen.getByRole('region', { name: CAFE })).queryByRole('combobox')).toBeNull();
  });
});
