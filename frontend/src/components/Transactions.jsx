import { useEffect, useRef, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { getLedger } from '../api/ledger.js';
import { capitalize, fmtDayLong, fmtMoney, monthLabel } from '../lib/format.js';
import EntrySheet from './EntrySheet.jsx';
import { useIsMobile } from '../lib/useIsMobile.js';
import { MUTED, card, field, off, plainButton, tag } from '../lib/ui.js';

const box = { ...card, padding: '6px 18px' };

// Lines that aren't spending: listed, but greyed/tagged so the eye doesn't add them up.
const TAGS = {
  transfer: { text: 'transfer', title: 'Money moved, not spent (e.g. a card bill whose purchases are already listed)' },
  investment: { text: 'investment', title: 'Invested, not spent', kind: 'invested' },
  income: { text: 'income', title: 'Money in', kind: 'left' },
};
const PAGE_SIZE = 50;
const MAX_PAGES = 4;   // what one request can bring back (the server's limit is 200 lines)

/** A day's total says something only when it isn't simply the one line under it. */
const addsUp = (day, spent) => day.lines.length > 1 || spent !== Number(day.lines[0].amount);

/**
 * Every recorded line, newest first, in one list with a heading for each day (Phase 11; one list since
 * 14). Confirmed split entries appear item by item; the server keeps day totals whole even when a page
 * ends mid-day. `refreshKey` refetches after an in-app change elsewhere.
 *
 * An expense paid from a set-aside is tagged "from Phone" (Phase 13.3). The owner taps a line to
 * change it (Phase 13.4, EntrySheet); `onChanged(text)` lets the app refetch the figures, this list
 * included, and say what was done. The demo's lines are plain.
 */
export default function Transactions({ refreshKey = 0, readOnly = false, onChanged }) {
  const mobile = useIsMobile();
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
               style={{ ...field, flex: mobile ? '1 1 100%' : '1 1 240px', minWidth: 0 }} />
        <select aria-label="Month" value={month} onChange={(e) => setMonth(e.target.value)} style={{ ...field, flex: mobile ? '1 1 0' : '0 1 160px', minWidth: 0 }}>
          <option value="">All months</option>
          {[...(months.data ?? [])].reverse().map((m) => <option key={m} value={m}>{monthLabel(m)}</option>)}
        </select>
        <select aria-label="Category" value={category} onChange={(e) => setCategory(e.target.value)} style={{ ...field, flex: mobile ? '1 1 0' : '0 1 190px', minWidth: 0 }}>
          <option value="">All categories</option>
          {Object.keys(taxonomy.data ?? {}).map((c) => <option key={c} value={c}>{c}</option>)}
        </select>
      </div>

      {data && (
        <div style={{ fontSize: 13, color: MUTED }}>
          {data.count} {data.count === 1 ? 'line' : 'lines'} · <strong style={{ color: 'var(--text)' }}>{fmtMoney(data.totalSpent)}</strong> spent
          {Number(data.totalInvested) > 0 && <> · {fmtMoney(data.totalInvested)} invested</>}
        </div>
      )}

      {error && <div role="alert" style={{ ...box, padding: '14px 18px', color: 'var(--over)' }}>{error}</div>}
      {!data && loading && <div style={{ ...box, padding: '14px 18px', color: MUTED }}>Loading transactions…</div>}
      {data && days.length === 0 && (
        <div style={{ ...box, padding: '14px 18px', color: MUTED }}>No transactions match these filters.</div>
      )}

      {days.length > 0 && <div style={box}>{days.map((day, d) => {
        const spent = Number(data.dayTotals?.[day.date] ?? 0);
        return (
          <section key={day.date} aria-label={fmtDayLong(day.date)} style={{ marginTop: d ? 12 : 0 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, padding: '10px 0 6px', fontSize: 13, color: MUTED }}>
              <h3 style={{ margin: 0, fontSize: 13, fontWeight: 700 }}>{fmtDayLong(day.date)}</h3>
              {addsUp(day, spent) && <span>{spent > 0 ? `${fmtMoney(spent)} spent` : 'nothing spent'}</span>}
            </div>
            {day.lines.map((line) => {
              const other = TAGS[line.txnType];
              const muted = line.txnType === 'transfer';
              const row = { width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12,
                            padding: '9px 0', borderTop: '1px solid var(--line)', opacity: muted ? 0.6 : 1 };
              const content = (
                <>
                  <span style={{ minWidth: 0 }}>
                    <span style={{ display: 'block', fontSize: 14, fontWeight: 600, overflowWrap: 'anywhere' }}>{capitalize(line.label)}</span>
                    <span style={{ fontSize: 12, color: MUTED, marginTop: 2, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                      <span>{line.category}{line.subcategory ? ` · ${line.subcategory}` : ''}</span>
                      {line.splitItem && (
                        <span title={`Split from: ${line.entry}`} style={tag('heading')}>split</span>
                      )}
                      {other && <span title={other.title} style={tag(other.kind)}>{other.text}</span>}
                      {line.setAsideName && (
                        <span title={`Paid from your ${line.setAsideName} set-aside: what it covers isn't this month's everyday spending`}
                              style={tag('aside')}>from {line.setAsideName}</span>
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
      })}</div>}

      {data?.hasMore && (
        <button type="button" onClick={loadMore} disabled={loading}
                style={{ ...plainButton, alignSelf: 'center', ...(loading ? off : null) }}>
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
