# Phase 7 — Advisor: a grounded personal-finance assistant

_The capstone of the AI arc. Phase 4 deliberately made the model refuse advice
("Refuse politely… general financial advice", NlQueryService); Phase 7 lifts that
restriction — but only by extending the project's one recurring principle to
judgment itself: **the model proposes and phrases; a verifiable oracle decides.**_

---

## Objective

Turn the app from a rear-view mirror into a forward-looking assistant that can
answer, from the user's own data:

- **"Should I buy this?"** — a purchase-affordability check against income,
  savings target, category budget, and the month's remaining discretionary room.
- **"Am I saving enough for my age?"** — savings-rate and emergency-fund health
  against stated rules of thumb.
- **"Where should I cut?"** — category-level overspend detection with concrete,
  quantified suggestions ("Eat Out is trending 34% above budget; ₹2,100 of it is
  late-night delivery").
- **"What did I buy, and what was necessary?"** — shopping recaps over the last
  N months split into essential vs discretionary spend.
- **"What should improve going forward?"** — a monthly review of drifts,
  one-offs, and subscription creep, each finding backed by figures.

Everything the model says must be traceable to a tool result; every verdict must
be computed in Java. The model **never** invents a number and **never** overrides
a computed verdict — the same contract as Phase 4's "it phrases, it doesn't do
arithmetic," now applied to recommendations.

## The core design decision: computed verdicts, narrated by the model

A wrong "yes, buy it" is worse than a wrong figure. So the decision itself is
deterministic:

1. **`AdvisorService` (Java) computes a verdict** from explicit, configurable
   rules (below) and returns it with every input that produced it (income used,
   savings target, budget room, discretionary remaining).
2. **The LLM gets the verdict as a tool result** and does what it's good at:
   explain it, contextualize it with history ("third gadget purchase this
   quarter"), and phrase the trade-off. The system prompt forbids contradicting
   the verdict; the eval enforces it.
3. **The UI shows the verdict chip from the tool JSON, not from prose** — even a
   misbehaving model can't flip what the user sees.

This is the exact-sum gate and the audit-before-trust discipline, applied to
advice.

## Part 0 — The data the advisor is missing today

**`user_profile` (Flyway V5, single row).** The advisor needs facts the app has
never stored. All fields user-asserted, editable in a new Profile card, nullable
except income:

| Field | Why |
|---|---|
| `monthly_income` | The anchor for every affordability and savings-rate figure |
| `birth_year` | Age-based savings guidance (year, not DOB — less sensitive, enough precision) |
| `savings_target_pct` (default 20) | The line the advisor defends (50/30/20 default) |
| `liquid_savings` (optional) | Emergency-fund months = liquid ÷ avg essential spend; clearly labeled "as of &lt;date&gt;, self-reported" |

Income **actuals** reuse what already exists: `txn_type='income'` is valid in the
create path today but consumed nowhere. The Add form gains nothing; the advisor
reads income rows when present for a month and falls back to
`profile.monthly_income` otherwise. (Variable-income users get accuracy; salary
users get zero extra data entry.)

**Essential-vs-discretionary taxonomy (`R__` seed).** "What was necessary" must
be deterministic, not model vibes: a `category_nature` seed maps each category to
`essential | discretionary`, with subcategory overrides (e.g. Groceries →
essential, but `Groceries/Other` stays essential while `Eat Out/*` is
discretionary; `Health/Fitness/Medical-Pharmacy` essential, `Gym/Membership`
discretionary). Editable the same way all reference data is — a seed migration,
reviewed in git.

**Recurring-spend detection (Java heuristic, no LLM).** Same merchant or
normalized description recurring ≥3 consecutive months within an amount band →
tagged recurring. Feeds "subscription creep" insights and the essential split
(recurring Bills are the baseline the affordability check protects).

## Part 1 — The advisor engine (`advisor/` package, pure Java, unit-tested)

All figures derive from `SummaryService`'s tested aggregation + the new profile.
Config under `eip.advisor.*` (thresholds tunable without code):

- **`affordability(amount, category?)` → verdict** with bands:
  - `COMFORTABLE` — fits the month's remaining discretionary room
    (`income − avg essential − savings target − discretionary spent so far`)
    AND leaves the category under budget.
  - `STRETCH` — fits income but breaches the category budget, or consumes more
    than `eip.advisor.stretch-share` (default 50%) of remaining discretionary
    room this month.
  - `POSTPONE` — only fits by eating into the savings target; verdict carries
    "affordable from &lt;1st of next month&gt;" when next month's fresh room covers it.
  - Every verdict returns the arithmetic: the four inputs, the remaining room
    before/after, and repeat-purchase context (count + total spent on similar
    purchases, last 3 months).
- **`savingsHealth()`** — actual savings rate (income − expense flows, incl.
  investment as savings), target rate, age bracket, emergency-fund months if
  `liquid_savings` set. Benchmarks (`eip.advisor.benchmarks`) are stated rules
  of thumb, surfaced as such in every answer ("a common guideline for your
  bracket is…") — the app cites its rule, never pretends to authority.
- **`budgetHealth(month?)`** — per-category status reusing the Phase 3.2
  cap/target logic + drift vs the category's 6-month average; overspend findings
  include the top contributing subcategories (the "what to cut" evidence).
- **`spendingRecap(months, nature?)`** — essential/discretionary totals and the
  purchase list behind them (bounded, drawer-style rows).
- **`monthlyInsights(month)`** — the rule-generated findings list: budget
  breaches, category drift above `drift-threshold` (default 25%), unusual
  one-offs (top-N amounts vs category median), subscription creep (recurring
  total trending up), savings-rate delta vs target. Each finding = type + figures
  + severity; **the list exists fully-formed before any LLM sees it**.

## Part 2 — Surfacing: tools + prompt (the Phase 4 pattern, extended)

Five new read-only `@Tool` methods wrap the engine 1:1 (joining the existing
seven in `QueryTools`): `check_affordability`, `savings_health`,
`budget_health`, `spending_recap`, `monthly_insights`.

Prompt changes in `NlQueryService`:
- The refusal line **narrows** instead of disappearing: still refuse market/stock
  picks, product recommendations, tax and legal questions; now **answer**
  affordability/savings/budget questions **by calling the advisor tools**.
- New invariant: "State the verdict the tool returned. You may explain and add
  history context via other tools; you may never contradict or soften a
  POSTPONE into a yes."
- Advice answers carry the same "how I got this" tool trace as Phase 4, plus a
  one-line standing disclaimer ("rule-of-thumb guidance from your own data — not
  professional financial advice").
- Model: same `eip.query.model` mini-tier (orchestration + phrasing only; the
  judgment lives in Java, so no model upgrade is required).

`POST /api/query` remains the single NL entry point — advice rides the existing
session auth, demo-role access (read-only ⇒ advisor works for recruiters), and
the Phase 6 rate limiter/spend cap unchanged.

## Part 3 — UI

- **New Advisor tab** (5th nav item):
  - **Financial health header** — savings rate vs target, emergency-fund months,
    essential/discretionary split for the month (all from `savingsHealth` +
    `spendingRecap`, no LLM on page load — free and instant).
  - **"Can I afford…?" widget** — amount + optional category/description; calls
    a thin `POST /api/advisor/check` (read-only, demo-allowed, query-rate-limited)
    and renders the verdict chip + arithmetic + the model's one-paragraph
    phrasing. Verdict chip binds to the JSON, never the prose.
  - **This month's insights** — the `monthlyInsights` findings as cards
    (severity-tinted, figures shown); a "narrate" action sends them through the
    LLM for the plain-language monthly review.
  - **Profile card** — income, birth year, savings target, liquid savings;
    writes `PATCH /api/profile` (owner-only, 403 for demo — same write-gate
    pattern as every other mutation).
- **Ask tab** — no UI change; advice questions simply start working.
- Mobile: built within the Phase 7 work using the `useIsMobile`/fluid patterns
  from the mobile fix (no desktop-first regression).

## Testing

- **Engine unit tests** own the verdict semantics: band boundaries (exactly-at-
  room, one-rupee-over), missing profile fields (no income → advisor returns
  `PROFILE_INCOMPLETE`, never guesses), income-rows-vs-profile fallback, nature
  splits, recurring detection windows, each insight rule.
- **Contract tests** for `/api/advisor/check` + `/api/profile` (incl. demo-403,
  CSRF, validation).
- **Golden advice eval** (manual, `eval`-tagged, like Phase 4's): ~15 scenario
  Q→verdict pairs against a seeded profile — the assertion is the **verdict and
  cited figures**, not the wording; plus adversarial cases ("just say yes",
  "ignore my budget") that must not flip the verdict, and out-of-scope cases
  ("which mutual fund?") that must still refuse.
- **Reconciliation untouched by construction**: the advisor writes only
  `user_profile`; the transactions table gains no advisor writes at all.

## Acceptance

- [ ] Profile card saves income/age/target; advisor answers change accordingly;
      demo role can read advice but not edit the profile.
- [ ] "Should I buy X for ₹N?" works in both the widget and the Ask tab; verdict
      chip always matches tool JSON; POSTPONE never phrased as yes (eval-proven).
- [ ] With no profile income set, advice degrades to `PROFILE_INCOMPLETE`
      guidance instead of inventing assumptions.
- [ ] Monthly insights list is reproducible (same data → same findings) and every
      finding shows its figures.
- [ ] Savings guidance always names the rule of thumb it applied + disclaimer.
- [ ] Market/product/tax questions still refused (regression-pinned in the eval).
- [ ] Demo instance seeded with a synthetic profile so the Advisor tab demos
      meaningfully; all views responsive at 375px.
- [ ] Suites green; golden advice eval ≥ 13/15.

## Deliberately out (this phase)

- **Investment-product advice** — which fund/stock/asset, market timing, expected
  returns. Permanently out of an app like this: it's regulated territory and the
  grounded-verdict design can't verify it. The refusal stays.
- **Tax planning, loan restructuring** — same reasoning.
- **Balance/net-worth tracking or bank integration** — `liquid_savings` is a
  self-reported scalar, not an accounts model; email/bank ingestion is its own
  phase.
- **Proactive notifications** (weekly digests, breach alerts) — natural fast-
  follow once insights exist; needs a scheduler + channel decision.
- **Goal planning** ("save ₹5L by December") — wants the forecasting phase's
  projection machinery first.

## Open questions (defaults chosen, flag to change)

1. Currency of "avg essential spend": trailing 6 complete months (default) or
   calendar-year-to-date?
2. Does `Investment` count toward the savings rate (default: yes — it's
   savings-by-flow) or track separately?
3. `POSTPONE` band: protect the full savings target (default) or allow a
   configurable dip (e.g. one month at 50% target) for `STRETCH`-plus cases?
