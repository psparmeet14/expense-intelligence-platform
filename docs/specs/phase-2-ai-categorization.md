# Phase 2 · AI-Assisted Categorization — Spec

_Status: draft for review · supersedes the "AI categorization" bullet in Phase 0's deferred list_
_Depends on: Phase 1.x (read API, `transactions` / `merchant_map` tables), curated-correction-file pattern (`reclassify.py` / `recategorize.py`)_

---

## 1 · Goal & scope

Enrich transactions with a **normalized merchant** and a **subcategory**, using a rule-first → LLM-fallback pipeline. The LLM never silently rewrites trusted data: low-confidence output lands as `pending_review`, matching the same human-in-the-loop discipline already used for the CC-settlement and ATM-cash reclassifications.

**In scope (v1):**
1. `merchant` extraction on all rows (rule-first via `merchant_map`, LLM fallback on miss).
2. `subcategory` assignment, constrained to the closed taxonomy in the Appendix — enrichment *within* the row's already-trusted top-level category (never overrides it).
3. An **audit mode** that runs the LLM *blind* on the 1,124 labelled rows and reports **top-level category** accuracy vs. the existing human categories — the trust gate for any future live rollout. (Merchant and subcategory have no ground truth → spot-checked, not scored.)
4. Schema: `merchant`, `subcategory`, `categorization_source`, `categorization_confidence`, `categorization_status` columns + a `category_subcategory` seed table, all introduced via **Flyway** (this is the schema change that triggers adopting it — noted in the settlement spec §6).
5. LLM access behind a domain **port** (`Categorizer` interface), Spring AI OpenAI adapter as the impl. Deterministic (temperature 0), closed-set output, structured (record) response.
6. Idempotent, re-runnable batch job — same operational contract as `load.py`.

**Explicitly NOT in scope (v1):** live per-transaction categorization (§2), an in-app review-queue UI (§8 — headless in v1), Tier-2 line-item splitting, and auto-mutating `merchant_map` from LLM output (§7 keeps a human gate).

---

## 2 · Key decision: batch-first, not live-first

**Chosen: batch backfill first. Live categorization deferred until a write path exists.**

**Reasoning.** Every row today enters through the sheet→loader and already has a human-assigned top-level category. There is no un-categorized write path — the in-app entry form and n8n ingestion are both deferred by standing decision. Live categorization would serve a consumer that doesn't exist yet. Batch-first is the only thing needed now, **and** the existing rows are a free labelled eval set: run the model blind, compare to the human category, get a real precision number before trusting it live.

**Trade-off.** You give up instant categorization on new entries. But that can't be demoed today (no form), and live-first would skip the eval harness that makes the AI layer trustworthy. Batch-first strictly dominates given current state.

**Anti-pattern avoided:** wiring an LLM call into a hot write path before you've measured the model's accuracy on your own data.

---

## 3 · Two modes

The batch job (a Spring `CommandLineRunner`, see §11) runs in one of two modes:

| Mode | Input the model sees | Writes | Purpose |
|---|---|---|---|
| **`enrich`** | `description` + the row's **known** top-level category (+ that category's valid subcategories) | `merchant`, `subcategory`, `source`, `confidence`, `status` | Fill merchant + subcategory, *respecting* the trusted category (low stakes, checkable). |
| **`audit`** | `description` only (**category hidden**) | nothing (report only) | Measure blind top-level category accuracy vs. the human label → the live-rollout gate. |

`enrich` never overrides the top-level category, so it can't regress trusted data. It only ever picks a subcategory from the closed set valid **for that row's category** (see Appendix), so cross-category assignment is structurally impossible. `audit` is read-only and produces the accuracy report in §10.

---

## 4 · Domain model (Clean Architecture)

Keep the LLM at the edge. Business rules (confidence gating, source precedence, taxonomy validation) live in the service, not in the adapter and not in SQL.

```
CategorizationService (application)
  ├─ MerchantMapLookup        (rule layer — port over merchant_map)
  ├─ SubcategoryCatalog       (port over category_subcategory seed — valid children per category)
  ├─ Categorizer              (PORT — the only LLM seam)
  │     └─ SpringAiCategorizer (adapter: ChatClient + OpenAI)
  └─ ConfidenceGate           (pure domain policy: score + validity -> status)

Value objects (records, immutable):
  CategorizationInput   { description, knownCategory?, allowedSubcategories }
  CategorizationResult  { merchant, category, subcategory, confidence, source, status }

Enums:
  Source  = RULE | LLM
  Status  = AUTO_CONFIRMED | PENDING_REVIEW | REJECTED
```

**Why the port matters — and what it does *not* buy you.** Spring AI's `ChatClient` is *already* provider-portable: you can repoint at Anthropic, Gemini, or Ollama by swapping the starter + config, with zero code change. So the `Categorizer` port is **not** for provider-swapping. Its value is dependency direction (Clean Architecture): it keeps a framework detail (`ChatClient`) out of the domain `CategorizationService`, so the service is unit-testable without Spring AI on the classpath, and it gives the confidence/taxonomy-validation policy a home. Putting `ChatClient` directly in the service would be the classic anti-pattern — a framework leaking into the domain, business rules bleeding into the adapter, untestable without the network.

---

## 5 · Pipeline & confidence gating

Per row:

1. **Rule layer first.** Normalize `description`, look up `merchant_map`. Hit → `source=RULE`, `confidence=1.0`, `status=AUTO_CONFIRMED`. Cheapest, deterministic, zero tokens. Over time this should absorb most traffic.
2. **LLM fallback on miss only.** Call `Categorizer` with the closed taxonomy in the prompt (§6). `source=LLM`.
3. **Gate** (`ConfidenceGate`, pure): `confidence ≥ HIGH` → `AUTO_CONFIRMED`; below → `PENDING_REVIEW`. Threshold is config, tuned from the §10 audit, not guessed.
4. **Validate the output against the taxonomy.** If the model returns a merchant that's empty, or a `subcategory` outside the valid set for the row's category → force `PENDING_REVIEW` regardless of self-reported confidence.

**Honest caveat (accuracy over agreement):** an LLM's self-reported confidence is a weak, uncalibrated signal — coarse triage, not truth. The *real* trust signal for this feature is the §10 blind-audit accuracy against your human labels. Don't oversell the confidence number in the UI later.

---

## 6 · Provider, model & prompt

**Pinned stack (verified July 2026):**
- **Starter:** `spring-ai-starter-model-openai` (the old `spring-ai-openai-spring-boot-starter` name is retired and won't resolve). Manage the version via `spring-ai-bom`.
- **Version line:** latest **stable 1.1.x**. Avoid the 2.0.0-Mx milestones for now — churny APIs (builder migrations, renamed properties, an M7 API-key regression). Revisit 2.0 once it's GA.
- **Model:** `gpt-4.1-nano` (~$0.10/$0.40 per 1M tokens) as the default — purpose-built for classification/extraction; `gpt-5.4-nano` is a drop-in alternative. Config-driven (`spring.ai.openai.chat.options.model`), so swapping to a Claude/Gemini starter later is config, not code.
- **Cost sanity check:** ~1,124 rows × one small call ≈ well under 1M input tokens total → **single-digit cents** for the whole backfill; Batch API halves it. Cost is not a design constraint at this scale — do not optimize it.

**Prompt design:**
- **Closed-set constraint.** Inject the 11 categories and, for `enrich`, only the **valid subcategories for that row's category** (Appendix). Instruct the model to pick *only* from that set — never invent a label. Anti-pattern: free-text output that fragments the taxonomy.
- **Structured output.** Use Spring AI's entity mapping (`ChatClient ... .entity(CategorizationResult.class)`) with a Java record. No brittle string parsing. Validate anyway (§5.4) — nano models are reliable on flat schemas but not infallible.
- **Determinism.** `temperature = 0`. Categorization is classification, not creativity.
- **Ask for a one-line rationale** alongside merchant/subcategory/confidence — useful in the review queue and during audit error analysis.
- **Multi-item cells** ("lunch (30) + tea (30)") are treated as one unit in v1 (one merchant/subcategory per row). They'll be noisy; that's acceptable and improves once Tier-2 line-item splitting lands. Flag, don't solve, here.

---

## 7 · The `merchant_map` feedback loop (human-gated)

The rule layer should *grow* so LLM calls shrink over time — but not automatically. Reuse your established provenance discipline:

- LLM results that a human confirms get appended to a **curated seed file** (e.g. `data/merchant_map.txt`), same pattern as `cc_settlements.txt` / `recategorizations.txt`, and re-applied on load.
- This keeps `merchant_map` auditable and reversible, and never lets unreviewed model output silently become a "rule."

Auto-promoting LLM guesses into `merchant_map` is explicitly out of scope — it would launder unreviewed predictions into your trusted rule layer.

---

## 8 · Review workflow (v1: headless)

Because v1 is batch + read-only-app, the "review queue" is a query, not a UI:

- `GET /api/transactions?status=pending_review` (extend the existing endpoint's filter — trivial reuse). Eyeball via API/psql.
- Human confirms/overrides; confirmations flow into the §7 seed file.

**The UI arrives with the first write path, not before.** A review-queue drawer (list `pending_review`, confirm/override buttons) is the natural first *write* endpoint — pair it with the entry-form work, one build with two payoffs. Live categorization UI is pointless until an un-categorized write path (form / n8n) exists.

---

## 9 · Idempotency & re-run semantics

Match `load.py`'s contract:

- Keyed on `transaction.id`. Default run fills only rows where `merchant IS NULL` (or `status = PENDING_REVIEW`).
- `--refresh` re-runs everything (after a prompt/model change).
- Re-running is safe and cheap for `RULE` hits (no tokens). Only `LLM`-sourced rows cost calls on refresh.
- Ordering vs. the loader: categorization runs **after** `load.py` + the reclassify/recategorize correction steps, so it sees the final corrected categories. Document this in `db/README.md` alongside the existing post-load steps.

---

## 10 · Evaluation (the audit deliverable)

The point of batch-first. `audit` mode produces a report over the labelled rows:

- **Overall top-level category accuracy** (blind LLM vs. human label).
- **Per-category precision/recall + a confusion matrix** — surfaces *which* categories the model confuses (e.g. Groceries vs Eat Out), where you'll add rules or refine the prompt.
- **Accuracy at each confidence bucket** — how you pick the `HIGH` threshold in §5 empirically instead of guessing.
- **Merchant + subcategory spot-check** — sample N rows for manual eyeballing (no ground truth → sampled, not scored).

Output as a small markdown/CSV report under `reports/`. This number is the go/no-go gate for ever enabling live categorization.

---

## 11 · Testing strategy

- **`ConfidenceGate`** — pure unit tests, exhaustive table of (score, validity) → status, boundary values at the threshold.
- **`SubcategoryCatalog` validation** — assert an out-of-set subcategory for a given category is rejected → `PENDING_REVIEW`.
- **`CategorizationService`** — stub the `Categorizer` port (canned high/low-confidence + out-of-taxonomy results); assert rule-before-LLM precedence, gating, and validation. No network.
- **`SpringAiCategorizer`** — thin adapter; contract-test request shaping and record mapping with a mocked `ChatClient`. Do **not** hit the live API in CI.
- **Structured-output mapping** — a test that representative model JSON deserializes into the record, including the out-of-set rejection path.
- **Integration** (Testcontainers, matching your existing setup) — run `enrich` against a seeded slice, assert `merchant`/`subcategory`/`status` populate and re-run is idempotent.
- Keep the live-API smoke test *manual / tagged*, not in the green suite.

---

## 12 · Schema (Flyway migration)

This is the schema change that triggers adopting Flyway (drop the compose init-mount for schema, keep data steps in the loader):

```sql
-- V<n>__ai_categorization.sql
ALTER TABLE transactions
  ADD COLUMN merchant                   TEXT,
  ADD COLUMN subcategory                TEXT,
  ADD COLUMN categorization_source      TEXT,     -- RULE | LLM | null
  ADD COLUMN categorization_confidence  NUMERIC,  -- nullable
  ADD COLUMN categorization_status      TEXT      -- AUTO_CONFIRMED | PENDING_REVIEW | REJECTED | null
    DEFAULT NULL;

-- Closed taxonomy, seeded like budgets. Parent category -> allowed child.
CREATE TABLE category_subcategory (
  category     TEXT NOT NULL,
  subcategory  TEXT NOT NULL,
  PRIMARY KEY (category, subcategory)
);
-- seed rows: see Appendix (one INSERT per (category, subcategory) pair)
```

Backfill existing rows to `NULL` status (uncategorized) so the first `enrich` run picks them up. `subcategory` is nullable and validated at write time against `category_subcategory`; not a hard FK on `transactions` so future/unknown categories don't block inserts.

---

## 13 · Open questions to confirm before execution

1. **Confidence threshold** — left as a config placeholder; set it *after* the §10 audit, agreed?
2. **Report location/format** — `reports/*.md` + `*.csv`, or fold into an endpoint?
3. **Repo push** — still private-and-unpushed per the last thread; confirm before Claude Code starts so `.gitignore` covers `data/`, secrets, and the new `reports/` dir.

_(Resolved since draft 1: provider = OpenAI nano via Spring AI 1.1.x §6; subcategory taxonomy defined → Appendix.)_

---

## Appendix · Subcategory taxonomy (seed for `category_subcategory`)

Rules: closed set, ≤5 per category, mutually exclusive; every enumerated category has an implicit **"Other"** target so low-confidence lands cleanly instead of hallucinating; some categories intentionally have none.

| Category | Subcategories |
|---|---|
| Bills | Insurance · Subscriptions · Loan/EMI · Financial Charges · Other |
| Eat Out/Order | Restaurant · Food Delivery · Cafe/Coffee · Snacks/Beverages |
| Groceries | Supermarket · Quick-commerce · Local/Kirana · Meat/Dairy |
| Health/Fitness | Gym/Membership · Sports/Coaching · Medical/Pharmacy · Supplements |
| Home | Furniture & Appliances · Household Supplies · Repairs/Maintenance · Decor |
| Investment | Mutual Funds/SIP · Stocks/Equity · Gold · Debt/FD · Crypto |
| Miscellaneous | Gifts & Donations · Fees & Charges · Other |
| Rent | _(none — single stream)_ |
| Shopping & Salon | Apparel · Electronics/Gadgets · Personal Care/Salon · Accessories |
| Transport | Fuel · Ride-hailing · Public Transit · Vehicle & Parking |
| Utilities | Electricity · Water · Gas · Internet · Mobile |

Adjust for how you actually spend (e.g. drop Gold if unused; promote Medical to top-level if it deserves its own budget). Subcategory is enrichment — it never changes the top-level category.
