# Phase 4 — Natural-Language Query ("how much did I spend on Eat Out in May?")

_Depends on: existing read API (months, budget-vs-actual, by-category, trend, transactions). Independent of Phase 3 — can ship before or after it._

---

## Objective

A query box on the dashboard that answers questions about the user's own data in natural language — **by orchestrating the existing, tested read endpoints via tool-calling.** First user-facing conversational AI feature; read-only, bounded, checkable.

## Key decision: tool-calling over endpoints, NOT text-to-SQL

**Chosen: the LLM selects and parameterizes tools that map 1:1 to the existing API; every number in the answer comes from `SummaryService`.**

- Your business math (budget deltas, %used, run-rate, fixed-vs-variable projection) lives in tested Java. Text-to-SQL would re-derive that math in generated SQL — unverifiable per-query, wrong in exactly the subtle ways you already solved (naive run-rate!), and an injection surface.
- Tool-calling gives a **closed, read-only capability set**: the model literally cannot express a write or an unbounded query.
- Trade-off: less flexible than SQL for exotic questions ("median transaction on rainy Tuesdays"). Correct trade — answer the 95% reliably; say "can't answer that" honestly for the rest.
- **Hard rule: the LLM never does arithmetic.** It orchestrates tools and phrases results. Any number in the answer must appear verbatim in a tool result. Sums/deltas the API doesn't provide → either add the aggregation server-side or decline; never let the model add numbers.

## Tools (closed set, all read-only, mapping to existing endpoints)

```
list_months()                                   -> /api/months
budget_vs_actual(month)                         -> /api/summary/budget-vs-actual
category_breakdown(month)                       -> /api/summary/by-category
spending_trend(from, to)                        -> /api/summary/trend
list_transactions(month, category?, txnType?, status?) -> /api/transactions
sum_categories(categories[], month?, from?, to?)        -> /api/summary/total          (Phase 4.1)
category_averages()                                     -> /api/summary/category-averages (Phase 3.2)
```
Implemented via Spring AI tool/function-calling against the service layer directly (in-process, not HTTP-looping back into itself). Month params validated against `list_months` range; category validated against the 11. Closed set = 7 tools (the last two added in Phase 4.1).

## Model note

Nano-tier is fine for classification but weak at multi-step tool orchestration. Use a **mini-tier** model for this feature (config: separate `spring.ai...model` override for the query ChatClient). Cost still trivial at personal-use volume; correct tool selection matters more than per-call price here.

## Scope guardrails (system prompt + code)

- Answers questions about **this app's data only**. Refuses: general financial advice, market questions, "should I buy X" (advisor is a later, separate feature — say so), anything requiring data the tools can't reach.
- Every answer states the month(s)/scope it used ("In May 2026, Eat Out/Order: ₹X of ₹Y budget").
- Multi-turn optional in v1: single-shot Q→A is enough; conversation memory is a fast-follow.
- If tools return empty/ambiguous ("May" → which year?): ask one clarifying question, don't guess across years.

## UI

- Query input on the dashboard (top bar or a side panel). Answer renders as text + optionally the relevant existing chart component re-used with the tool's data (e.g. a category question can render the donut filtered to that month). Reuse components; no new viz.
- Show the tools called (collapsible "how I got this") — cheap transparency, great portfolio demo.

## Evaluation (golden set — same discipline as the audit)

Before calling it done, a checked-in eval: ~20 Q→expected-answer pairs computed from known historical data ("Groceries total in 2025-11?" → the reconciled number). Run manually (tagged test) after any prompt/model change. The NL layer gets the same trust-but-verify treatment the categorizer got.

## Testing

- Tool functions: unit-tested parameter validation (bad month, bad category → structured error the model can recover from).
- Orchestration: stubbed ChatClient contract tests for tool-call request/response mapping.
- Golden-set eval: manual/tagged, not CI.
- Guardrail tests: advice questions → refusal template; ambiguous month → clarify.

## Acceptance

- [ ] Query box answers the golden set correctly (≥18/20, misses analyzed).
- [ ] All five tools wired, read-only, validated params.
- [ ] No arithmetic in the LLM: answers only contain tool-returned numbers (spot-audit transcripts).
- [ ] Advice/out-of-scope questions refuse with the advisor-is-coming message.
- [ ] Tool-call transparency panel renders.
- [ ] Separate model config for the query client; nano remains for categorization.
