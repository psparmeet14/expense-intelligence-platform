import { useEffect, useRef, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { getLedger } from '../api/ledger.js';
import { capitalize, fmtDayLong, fmtMoney, monthLabel } from '../lib/format.js';
import EntrySheet from './EntrySheet.jsx';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '6px 18px' };
const field = { padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff', fontFamily: 'inherit', color: 'inherit' };

// Lines that aren't spending: listed, but greyed/tagged so the eye doesn't add them up.
const TAGS = {
  transfer: { text: 'transfer', title: 'Money moved, not spent (e.g. a card bill whose purchases are already listed)', bg: 'oklch(0.95 0.004 260)', fg: 'oklch(0.5 0.01 260)' },
  investment: { text: 'investment', title: 'Invested, not spent', bg: 'oklch(0.95 0.03 255)', fg: 'oklch(0.45 0.08 255)' },
  income: { text: 'income', title: 'Money in', bg: 'oklch(0.95 0.04 150)', fg: 'oklch(0.42 0.1 150)' },
};
const tagStyle = (t) => ({ fontSize: 11, fontWeight: 600, padding: '1px 7px', borderRadius: 999, background: t.bg, color: t.fg, whiteSpace: 'nowrap' });
const SET_ASIDE_TAG = { bg: 'oklch(0.95 0.035 180)', fg: 'oklch(0.42 0.08 180)' };
const PAGE_SIZE = 50;
const MAX_PAGES = 4;   // what one request can bring back (the server's limit is 200 lines)

/**
 * Every recorded line, newest first, grouped by day (Phase 11). Confirmed split entries appear
 * item by item; the server keeps day totals whole even when a page ends mid-day. `refreshKey`
 * refetches after an in-app change elsewhere.
 *
 * An expense paid from a set-aside is tagged "from Phone" (Phase 13.3). The owner taps a line to
 * change it (Phase 13.4, EntrySheet); `onChanged(text)` lets the app refetch the figures, this list
 * included, and say what was done. The demo's lines are plain.
 */
export default function Transactions({ refreshKey = 0, readOnly = false, onChanged }) {
  const months = useApi('/api/months', refreshKey);
  const taxonomy = useApi('/api/taxonomy');
  const [open, setOpen] = useState(null);   // the line whose sheet is open
  const [search, setSearch] = useState('');
  const [q, setQ] = useState('');
  const [month, setMonth] = useState('');
  const [category, setCategory] = useState('');
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  // Search as you type, without a request per keystroke.
  useEffect(() => {
    const t = setTimeout(() => setQ(search.trim()), 300);
    return () => clearTimeout(t);
  }, [search]);

  // Any filter change starts again from the first page; after a change to an entry, as many pages
  // as were on screen come back, so the list doesn't jump.
  const shown = useRef({ filters: null, pages: 1 });
  useEffect(() => {
    const ctrl = new AbortController();
    const filters = JSON.stringify([month, category, q]);
    const pages = shown.current.filters === filters ? shown.current.pages : 1;
    shown.current = { filters, pages };
    setLoading(true);
    setError(null);
    getLedger({ size: pages * PAGE_SIZE, month, category, q }, ctrl.signal)
      .then((page) => { setData({ ...page, page: pages - 1 }); setLoading(false); })
      .catch((err) => { if (err.name !== 'AbortError') { setError(err.message); setLoading(false); } });
    return () => ctrl.abort();
  }, [month, category, q, refreshKey]);

  async function loadMore() {
    setLoading(true);
    try {
      const next = await getLedger({ page: data.page + 1, size: PAGE_SIZE, month, category, q });
      setData({ ...next, lines: [...data.lines, ...next.lines], dayTotals: { ...data.dayTotals, ...next.dayTotals } });
      shown.current.pages = Math.min(MAX_PAGES, next.page + 1);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  // Group consecutive lines by day (the server already sorts newest first).
  const days = [];
  for (const line of data?.lines ?? []) {
    const last = days[days.length - 1];
    if (last && last.date === line.date) last.lines.push(line);
    else days.push({ date: line.date, lines: [line] });
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap' }}>
        <input aria-label="Search" type="search" placeholder="Search items or merchants…"
               value={search} onChange={(e) => setSearch(e.target.value)}
               style={{ ...field, flex: '1 1 240px', minWidth: 0 }} />
        <select aria-label="Month" value={month} onChange={(e) => setMonth(e.target.value)} style={{ ...field, flex: '0 1 160px' }}>
          <option value="">All months</option>
          {[...(months.data ?? [])].reverse().map((m) => <option key={m} value={m}>{monthLabel(m)}</option>)}
        </select>
        <select aria-label="Category" value={category} onChange={(e) => setCategory(e.target.value)} style={{ ...field, flex: '0 1 190px' }}>
          <option value="">All categories</option>
          {Object.keys(taxonomy.data ?? {}).map((c) => <option key={c} value={c}>{c}</option>)}
        </select>
      </div>

      {data && (
        <div style={{ fontSize: 13, color: MUTED }}>
          {data.count} {data.count === 1 ? 'line' : 'lines'} · <strong style={{ color: 'oklch(0.3 0.01 260)' }}>{fmtMoney(data.totalSpent)}</strong> spent
          {Number(data.totalInvested) > 0 && <> · {fmtMoney(data.totalInvested)} invested</>}
        </div>
      )}

      {error && <div role="alert" style={{ ...card, padding: '14px 18px', color: 'oklch(0.5 0.15 25)' }}>{error}</div>}
      {!data && loading && <div style={{ ...card, padding: '14px 18px', color: MUTED }}>Loading transactions…</div>}
      {data && days.length === 0 && (
        <div style={{ ...card, padding: '14px 18px', color: MUTED }}>No transactions match these filters.</div>
      )}

      {days.map((day) => {
        const spent = Number(data.dayTotals?.[day.date] ?? 0);
        return (
          <section key={day.date} style={card} aria-label={fmtDayLong(day.date)}>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, padding: '10px 0 8px',
                          borderBottom: '1px solid oklch(0.94 0.004 260)', fontSize: 13 }}>
              <span style={{ fontWeight: 700 }}>{fmtDayLong(day.date)}</span>
              <span style={{ color: MUTED }}>{spent > 0 ? `${fmtMoney(spent)} spent` : 'nothing spent'}</span>
            </div>
            {day.lines.map((line) => {
              const tag = TAGS[line.txnType];
              const muted = line.txnType === 'transfer';
              const row = { width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12,
                            padding: '9px 0', borderTop: '1px solid oklch(0.97 0.003 260)', opacity: muted ? 0.6 : 1 };
              const content = (
                <>
                  <span style={{ minWidth: 0 }}>
                    <span style={{ display: 'block', fontSize: 14, fontWeight: 600, overflowWrap: 'anywhere' }}>{capitalize(line.label)}</span>
                    <span style={{ fontSize: 12, color: MUTED, marginTop: 2, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                      <span>{line.category}{line.subcategory ? ` · ${line.subcategory}` : ''}</span>
                      {line.splitItem && (
                        <span title={`Split from: ${line.entry}`} style={tagStyle({ bg: 'oklch(0.96 0.02 75)', fg: 'oklch(0.48 0.09 75)' })}>split</span>
                      )}
                      {tag && <span title={tag.title} style={tagStyle(tag)}>{tag.text}</span>}
                      {line.setAsideName && (
                        <span title={`Paid from your ${line.setAsideName} set-aside: what it covers isn't this month's everyday spending`}
                              style={tagStyle(SET_ASIDE_TAG)}>from {line.setAsideName}</span>
                      )}
                    </span>
                  </span>
                  <span style={{ fontSize: 14, fontWeight: muted ? 500 : 600, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>
                    {fmtMoney(line.amount)}
                  </span>
                </>
              );
              return readOnly ? <div key={line.id} style={row}>{content}</div> : (
                <button key={line.id} type="button" onClick={() => setOpen(line)}
                        style={{ border: 'none', background: 'none', font: 'inherit', color: 'inherit', textAlign: 'left',
                                 cursor: 'pointer', ...row }}>
                  {content}
                </button>
              );
            })}
          </section>
        );
      })}

      {data?.hasMore && (
        <button type="button" onClick={loadMore} disabled={loading}
                style={{ alignSelf: 'center', padding: '9px 18px', borderRadius: 9, fontSize: 14, fontWeight: 600,
                         cursor: loading ? 'default' : 'pointer', border: '1px solid oklch(0.88 0.006 260)',
                         background: '#fff', color: 'oklch(0.35 0.015 260)' }}>
          {loading ? 'Loading…' : `Load more (${data.lines.length} of ${data.count})`}
        </button>
      )}

      {open && (
        <EntrySheet line={open} onClose={() => setOpen(null)}
                    onChanged={(text) => { if (text) setOpen(null); onChanged?.(text); }} />
      )}
    </div>
  );
}
