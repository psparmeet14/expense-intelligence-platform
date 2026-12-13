import { useEffect, useState } from 'react';
import { useApi } from '../api/useApi.js';
import { getLedger } from '../api/ledger.js';
import { payFrom } from '../api/setAsides.js';
import { fmtDayLong, monthLabel } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '6px 18px' };
const field = { padding: '8px 10px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff', fontFamily: 'inherit', color: 'inherit' };

// Ledger amounts keep their paise (1,234.50); the dashboard's whole-rupee fmtINR would hide them.
const inr = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 0, maximumFractionDigits: 2 });
const money = (n) => inr.format(n);

const capitalize = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s);

// Lines that aren't spending: listed, but greyed/tagged so the eye doesn't add them up.
const TAGS = {
  transfer: { text: 'transfer', title: 'Money moved, not spent (e.g. a card bill whose purchases are already listed)', bg: 'oklch(0.95 0.004 260)', fg: 'oklch(0.5 0.01 260)' },
  investment: { text: 'investment', title: 'Invested, not spent', bg: 'oklch(0.95 0.03 255)', fg: 'oklch(0.45 0.08 255)' },
  income: { text: 'income', title: 'Money in', bg: 'oklch(0.95 0.04 150)', fg: 'oklch(0.42 0.1 150)' },
};
const tagStyle = (t) => ({ fontSize: 11, fontWeight: 600, padding: '1px 7px', borderRadius: 999, background: t.bg, color: t.fg, whiteSpace: 'nowrap' });
const SET_ASIDE_TAG = { bg: 'oklch(0.95 0.035 180)', fg: 'oklch(0.42 0.08 180)' };
const textBtn = { padding: 0, border: 'none', background: 'none', fontSize: 12, fontWeight: 600, cursor: 'pointer',
                  color: 'oklch(0.45 0.08 255)', fontFamily: 'inherit' };

/**
 * Every recorded line, newest first, grouped by day (Phase 11). Confirmed split entries appear
 * item by item; the server keeps day totals whole even when a page ends mid-day. `refreshKey`
 * refetches after an in-app change elsewhere.
 *
 * Phase 13.3: an expense paid from a set-aside is tagged "from Phone". Once a set-aside exists,
 * the owner can move an expense to one, or back to this month's money ("Pay from…"); a split
 * entry moves as a whole. `onChanged` lets the app refetch the figures that depend on it.
 */
export default function Transactions({ refreshKey = 0, readOnly = false, onChanged }) {
  const months = useApi('/api/months', refreshKey);
  const taxonomy = useApi('/api/taxonomy');
  const setAsides = useApi('/api/set-asides', refreshKey).data?.items ?? [];
  const [moving, setMoving] = useState(null);   // the line whose "Pay from" picker is open
  const [moveError, setMoveError] = useState(null);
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

  // Any filter change starts again from the first page.
  useEffect(() => {
    const ctrl = new AbortController();
    setLoading(true);
    setError(null);
    getLedger({ month, category, q }, ctrl.signal)
      .then((page) => { setData(page); setLoading(false); })
      .catch((err) => { if (err.name !== 'AbortError') { setError(err.message); setLoading(false); } });
    return () => ctrl.abort();
  }, [month, category, q, refreshKey]);

  async function loadMore() {
    setLoading(true);
    try {
      const next = await getLedger({ page: data.page + 1, month, category, q });
      setData({ ...next, lines: [...data.lines, ...next.lines], dayTotals: { ...data.dayTotals, ...next.dayTotals } });
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  async function move(line, value) {
    setMoveError(null);
    try {
      const done = await payFrom(line.txnId, value === '' ? null : Number(value));
      setData((d) => ({ ...d, lines: d.lines.map((l) => (l.txnId === line.txnId
        ? { ...l, setAsideId: done.setAsideId, setAsideName: done.setAsideName } : l)) }));
      setMoving(null);
      onChanged?.();
    } catch (err) {
      setMoveError(err.status === 403 ? 'Read-only demo — sign in as owner to change this.' : err.message);
    }
  }
  const canMove = !readOnly && setAsides.length > 0;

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
          {data.count} {data.count === 1 ? 'line' : 'lines'} · <strong style={{ color: 'oklch(0.3 0.01 260)' }}>{money(data.totalSpent)}</strong> spent
          {Number(data.totalInvested) > 0 && <> · {money(data.totalInvested)} invested</>}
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
              <span style={{ color: MUTED }}>{spent > 0 ? `${money(spent)} spent` : 'nothing spent'}</span>
            </div>
            {day.lines.map((line) => {
              const tag = TAGS[line.txnType];
              const muted = line.txnType === 'transfer';
              return (
                <div key={line.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12,
                                            padding: '9px 0', borderTop: '1px solid oklch(0.97 0.003 260)', opacity: muted ? 0.6 : 1 }}>
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontSize: 14, fontWeight: 600, overflowWrap: 'anywhere' }}>{capitalize(line.label)}</div>
                    <div style={{ fontSize: 12, color: MUTED, marginTop: 2, display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                      <span>{line.category}{line.subcategory ? ` · ${line.subcategory}` : ''}</span>
                      {line.splitItem && (
                        <span title={`Split from: ${line.entry}`} style={tagStyle({ bg: 'oklch(0.96 0.02 75)', fg: 'oklch(0.48 0.09 75)' })}>split</span>
                      )}
                      {tag && <span title={tag.title} style={tagStyle(tag)}>{tag.text}</span>}
                      {line.setAsideName && (
                        <span title={`Paid from your ${line.setAsideName} set-aside: what it covers isn't this month's everyday spending`}
                              style={tagStyle(SET_ASIDE_TAG)}>from {line.setAsideName}</span>
                      )}
                      {canMove && line.txnType === 'expense' && moving !== line.id && (
                        <button type="button" style={textBtn} aria-label={`Pay ${line.label} from…`}
                                onClick={() => { setMoving(line.id); setMoveError(null); }}>Pay from…</button>
                      )}
                    </div>
                    {moving === line.id && (
                      <div style={{ display: 'flex', gap: 8, alignItems: 'center', marginTop: 6, flexWrap: 'wrap' }}>
                        <select aria-label="Pay from" value={line.setAsideId == null ? '' : String(line.setAsideId)}
                                onChange={(e) => move(line, e.target.value)} style={{ ...field, padding: '5px 8px', fontSize: 13 }}>
                          <option value="">This month's money</option>
                          {setAsides.map((a) => <option key={a.id} value={String(a.id)}>{a.name} set-aside</option>)}
                        </select>
                        <button type="button" style={{ ...textBtn, color: MUTED }} onClick={() => setMoving(null)}>Cancel</button>
                        {line.splitItem && <span style={{ fontSize: 12, color: MUTED }}>Moves the whole entry.</span>}
                        {moveError && <span role="alert" style={{ fontSize: 12, color: 'oklch(0.5 0.15 25)' }}>{moveError}</span>}
                      </div>
                    )}
                  </div>
                  <div style={{ fontSize: 14, fontWeight: muted ? 500 : 600, whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>
                    {money(line.amount)}
                  </div>
                </div>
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
    </div>
  );
}
