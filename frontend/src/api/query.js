import { apiFetch } from './http.js';
import { isHome } from '../lib/home.js';

const ASK_MS = 60000;   // the AI looks up several figures before it answers

/**
 * Ask a natural-language question about the user's own data (Phase 4). Read-only.
 * Returns { answer, toolsUsed: [{ tool, params }] }. Throws with `.status` on error;
 * a 503 means no answer is possible right now — the backend has no LLM configured, or
 * the model provider failed — and its ProblemDetail `detail` (the error's message) says
 * which, in words fit to show the user.
 */
export function askQuery(question, signal) {
  return apiFetch('/api/query', { method: 'POST', body: { question }, signal, ...(isHome() ? { timeoutMs: ASK_MS } : {}) });
}
