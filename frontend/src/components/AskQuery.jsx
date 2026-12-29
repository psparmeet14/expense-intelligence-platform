import { useState } from 'react';
import { askQuery } from '../api/query.js';
import { currentMonth, monthName, previousMonth } from '../lib/format.js';
import { useIsMobile } from '../lib/useIsMobile.js';
import { MUTED, card, field, mainButton, off, plainButton } from '../lib/ui.js';

/** About the last full month, so they always have an answer. */
function examples() {
  const ym = previousMonth(currentMonth());
  const month = `${monthName(ym)} ${ym.slice(0, 4)}`;
  return [
    `How much did I spend on Groceries in ${month}?`,
    `What is my Eat Out/Order budget vs actual in ${month}?`,
    `What were my biggest Transport expenses in ${month}?`,
  ];
}

/** Render a tool invocation as `tool(k=v, k=v)` for the transparency panel. */
function fmtTool(t) {
  const params = Object.entries(t.params || {}).map(([k, v]) => `${k}=${v}`).join(', ');
  return `${t.tool}(${params})`;
}

/**
 * Phase 4 — natural-language query box. Read-only: the answer and every number in it come from
 * the backend's tool-calling over the tested read services; this component only renders. The
 * "how I got this" panel lists the exact tools the model called, so an answer is auditable.
 */
export default function AskQuery() {
  const mobile = useIsMobile();
  const [question, setQuestion] = useState('');
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState(null);   // { answer, toolsUsed }
  const [error, setError] = useState(null);
  const [showTools, setShowTools] = useState(false);

  async function submit(e) {
    e.preventDefault();
    const q = question.trim();
    if (!q || busy) return;
    setBusy(true); setError(null); setResult(null); setShowTools(false);
    try {
      setResult(await askQuery(q));
    } catch (err) {
      // 503 = no LLM configured (dev) or the model provider is down (Phase 9) — the server's
      // ProblemDetail says which, so show it rather than guessing.
      setError(err.status === 429
        ? 'Rate limit reached — a few questions per minute keeps the demo affordable. Try again shortly.'
        : err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div style={{ maxWidth: 720 }}>
      <form onSubmit={submit} style={{ display: 'flex', gap: 10 }}>
        <input aria-label="Question" type="text" value={question} disabled={busy}
               placeholder="Ask about your spending…"
               onChange={(e) => setQuestion(e.target.value)} style={{ ...field, flex: 1 }} />
        <button type="submit" disabled={!question.trim() || busy}
                style={{ ...mainButton, padding: '10px 20px', ...(question.trim() && !busy ? null : off) }}>
          {busy ? 'Asking…' : 'Ask'}
        </button>
      </form>

      {/* One line on a phone, which scrolls sideways: three lines of examples pushed the month down. */}
      <div style={{ marginTop: 10, display: 'flex', gap: 6, ...(mobile ? { overflowX: 'auto', scrollbarWidth: 'none' } : { flexWrap: 'wrap' }) }}>
        <span style={{ fontSize: 12, color: MUTED, alignSelf: 'center' }}>Try:</span>
        {examples().map((ex) => (
          <button key={ex} type="button" onClick={() => setQuestion(ex)} disabled={busy}
                  style={{ ...plainButton, padding: '4px 10px', borderRadius: 999, fontSize: 13, fontWeight: 500, flex: 'none' }}>
            {ex}
          </button>
        ))}
      </div>

      {error && (
        <div role="alert" style={{ ...card, marginTop: 16, borderColor: 'var(--over)', color: 'var(--over)', fontSize: 14 }}>
          {error}
        </div>
      )}

      {result && (
        <div style={{ ...card, marginTop: 16 }}>
          <div style={{ fontSize: 16, lineHeight: 1.5, color: 'var(--text)', whiteSpace: 'pre-wrap' }}>
            {result.answer}
          </div>
          {result.toolsUsed?.length > 0 && (
            <div style={{ marginTop: 14, borderTop: '1px solid var(--line)', paddingTop: 10 }}>
              <button type="button" onClick={() => setShowTools((s) => !s)}
                      style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer',
                               fontSize: 12, fontWeight: 600, color: MUTED }}>
                {showTools ? '▾ ' : '▸ '}How I got this ({result.toolsUsed.length})
              </button>
              {showTools && (
                <ul style={{ margin: '8px 0 0', paddingLeft: 18, fontSize: 13, color: MUTED }}>
                  {result.toolsUsed.map((t, i) => (
                    <li key={i} style={{ marginBottom: 2 }}>
                      <code style={{ fontFamily: 'ui-monospace,Menlo,monospace' }}>{fmtTool(t)}</code>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
