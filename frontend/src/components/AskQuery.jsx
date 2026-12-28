import { useState } from 'react';
import { askQuery } from '../api/query.js';
import { currentMonth, monthName, previousMonth } from '../lib/format.js';

const MUTED = 'oklch(0.52 0.012 260)';
const card = { background: '#fff', border: '1px solid oklch(0.92 0.004 260)', borderRadius: 12, padding: '18px 20px' };
const field = { padding: '10px 12px', borderRadius: 8, border: '1px solid oklch(0.88 0.006 260)', fontSize: 14, boxSizing: 'border-box', background: '#fff' };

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
                style={{ padding: '10px 20px', borderRadius: 8, border: 'none', fontSize: 14, fontWeight: 600,
                         cursor: question.trim() && !busy ? 'pointer' : 'default',
                         background: question.trim() && !busy ? 'oklch(0.5 0.13 255)' : 'oklch(0.9 0.02 255)',
                         color: question.trim() && !busy ? '#fff' : 'oklch(0.6 0.03 255)' }}>
          {busy ? 'Asking…' : 'Ask'}
        </button>
      </form>

      <div style={{ marginTop: 10, display: 'flex', flexWrap: 'wrap', gap: 6 }}>
        <span style={{ fontSize: 11.5, color: MUTED, alignSelf: 'center' }}>Try:</span>
        {examples().map((ex) => (
          <button key={ex} type="button" onClick={() => setQuestion(ex)} disabled={busy}
                  style={{ padding: '3px 9px', borderRadius: 999, border: '1px solid oklch(0.88 0.006 260)',
                           background: '#fff', color: 'oklch(0.4 0.012 260)', fontSize: 12, cursor: 'pointer' }}>
            {ex}
          </button>
        ))}
      </div>

      {error && (
        <div role="alert" style={{ ...card, marginTop: 16, borderColor: 'oklch(0.8 0.08 25)', color: 'oklch(0.45 0.15 25)', fontSize: 13.5 }}>
          {error}
        </div>
      )}

      {result && (
        <div style={{ ...card, marginTop: 16 }}>
          <div style={{ fontSize: 15, lineHeight: 1.5, color: 'oklch(0.24 0.01 260)', whiteSpace: 'pre-wrap' }}>
            {result.answer}
          </div>
          {result.toolsUsed?.length > 0 && (
            <div style={{ marginTop: 14, borderTop: '1px solid oklch(0.94 0.004 260)', paddingTop: 10 }}>
              <button type="button" onClick={() => setShowTools((s) => !s)}
                      style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer',
                               fontSize: 12, fontWeight: 600, color: MUTED }}>
                {showTools ? '▾ ' : '▸ '}How I got this ({result.toolsUsed.length})
              </button>
              {showTools && (
                <ul style={{ margin: '8px 0 0', paddingLeft: 18, fontSize: 12.5, color: MUTED }}>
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
