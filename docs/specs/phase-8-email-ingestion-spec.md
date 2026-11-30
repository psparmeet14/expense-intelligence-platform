# Phase 8 — Email ingestion: bank alerts → transactions

_The manual-entry killer. Ordering vs Phase 7 (Advisor) is flexible — they share
no code; this phase feeds the data the advisor consumes._

---

## Objective

Every card/UPI/account transaction already generates a bank alert email. Capture
those alerts automatically so day-to-day spending records itself: parsed
deterministically where possible, gated through review where not, deduplicated
against the app's other capture paths, and categorized by the existing Phase 2/3
machinery. Target end-state: the user types nothing for electronic spend; the
app form remains only for cash.

**Non-negotiables carried over from the rest of the system:**
- Parsing is **audited before trusted** (the Phase 2 blind-audit discipline,
  applied to extraction) — nothing auto-commits until a template has earned it.
- Nothing is ever **silently dropped**: unparseable alerts land in a visible
  queue, not a log file.
- Ingestion runs **only on the local instance**. Real email never touches the
  VPS/demo. The demo gets fixture-driven screenshots, not a mailbox.
- Reconciliation stays green **by construction**: email rows get
  `source='email'` and are excluded from the sheet↔DB gate exactly like
  `source='app'` rows already are.

## The three hard problems (and the design answer to each)

### 1. Access: how the app reads email

**Decision: Gmail API, read-only scope, restricted by label.** The user's mail
is Gmail; the setup is:

- Gmail **filters** (set up once, in Gmail) label every bank-alert sender into
  `EIP/BankAlerts` — the filter list is part of the repo docs, the label is the
  contract.
- The app polls with `gmail.readonly` + query `label:EIP/BankAlerts after:<checkpoint>`.
  It can see the whole mailbox in principle (Google has no label-scoped OAuth),
  so the **query discipline is enforced in code and covered by a test** — the
  poller never issues a broader query.
- OAuth desktop flow once; the refresh token lives in `~/.eip/gmail-token.json`
  (outside the repo, gitignored path documented). No app passwords, no IMAP
  (basic-auth deprecation), no third-party inbound-mail service (a mail relay
  seeing financial data is a hard no).

Runs as a batch profile like enrich/split: `./mvnw spring-boot:run
-Dspring-boot.run.profiles=ingest` — on demand first, local cron later.
Checkpoint = last processed Gmail `internalDate` + a processed-id set for the
overlap window; re-runs are idempotent.

### 2. Parsing: templates first, model last, review always in between

Bank alerts are machine-generated from templates. So:

- **Tier 1 — deterministic template parsers.** One parser per (sender,
  alert-type): regex/DOM extraction of amount, date, merchant/VPA, account tail,
  direction (debit/credit), channel (UPI/card/NEFT). Each parser is written
  against a **fixture corpus** (real alerts, sanitized — account digits and
  names masked) and unit-tested against every fixture. Parsers declare a
  `templateId` + version; a parse records which template produced it.
- **Tier 2 — LLM fallback for unrecognized senders/layouts.** The alert text is
  **masked first** (account numbers, reference numbers → placeholders) and sent
  to the nano model for structured extraction. LLM extractions are *always*
  `PENDING_REVIEW` — no confidence gate exception, ever. A repeatedly-confirmed
  unknown template is the signal to write a Tier-1 parser for it (the
  merchant_map learn-a-rule pattern, applied to parsers; v1 keeps graduation
  manual — a report lists "senders with ≥5 confirmed LLM parses").
- **Tier 3 — unparseable.** Neither tier produced a plausible extraction (no
  amount found, ambiguous direction): the message lands in an **Unrecognized**
  list (subject + date + link-out, no stored body) so template drift is noticed
  the week it happens, not at month-end.

**Trust graduation (the audit gate):** every template starts in review-first
mode — its parses land `PENDING_REVIEW` even when extraction is structurally
perfect. A template earns **auto-confirm** only after `eip.ingest.trust-after`
(default 25) consecutive human-confirmed parses with zero corrections; one
correction resets it. The graduation state is data (`ingest_template` table),
visible in the UI, revocable by flag.

### 3. Dedup: one transaction, one row — across three capture paths

The app now has sheet-import (historical), app-form, and email rows. The
boundary rule evolves: **email becomes the primary path for electronic spend;
the app form is for cash; the sheet is frozen history.** Enforcement:

- **Within email:** `raw_ref = email:<gmail-message-id>` — Gmail ids are stable,
  so re-polling upserts instead of duplicating (same contract as the loader's
  `raw_ref`). Bank-side duplicate alerts (resend, both SMS-gateway and bank
  mail) are caught by a second key: `(account_tail, amount, direction,
  timestamp±10min)` → flagged `DUPLICATE_SUSPECT`, reviewed, never auto-merged.
- **Across paths:** an incoming email row matching an existing app/manual row on
  `(amount exact, date ±1 day)` — and account when the manual row has one — is
  **not inserted**; it lands in the review queue as a *link candidate* with both
  rows shown. Confirm-as-duplicate keeps the manual row and records the email id
  against it (so the same alert never re-proposes); confirm-as-distinct inserts.
  Money is never auto-deleted and never auto-double-counted; ambiguity always
  costs one click instead.
- **Transfers, the learned lesson:** card-bill payment alerts, own-account UPI
  transfers, and ATM withdrawals are classified `txn_type='transfer'` **at parse
  time** by template type (a bill-payment alert *is* a settlement) — the
  cc-settlement double-count bug of Phase 0 becomes structurally impossible for
  the email path.

## What happens after parse: reuse, don't rebuild

A confirmed extraction flows into the **existing** create path
(`TransactionCreateService` semantics): categorization via the Phase 3 suggest
pipeline (88+ learned rules first — UPI VPAs like `q1234@ybl` make the
merchant_map layer *more* valuable, since the raw merchant is cryptic), low
confidence → the existing Review queue, splits eligible for the Phase 5 batch.
New rows carry `source='email'`, `categorization_source` provenance, and the
alert timestamp as the transaction date. The Review UI gains one new section
(**Inbox** — pending email rows + link candidates + unrecognized list), reusing
the card/table components from the mobile work.

## Privacy & security posture

- Read-only Gmail scope; token local, never on VPS, never in repo; revocable in
  one click at myaccount.google.com.
- Stored per message: parsed fields + message-id + template-id. Raw bodies go to
  a **local gitignored cache** (`data/email-cache/`) purely for parser debugging,
  purgeable anytime; they are never inserted into the DB.
- LLM fallback sends **masked** text only (test-pinned: the masker's fixtures
  include every template family; an unmasked account number in an LLM request
  payload fails the test).
- Fixtures committed to the repo are sanitized by hand and reviewed — same rule
  as the correction files, and the same reason the repo stays private.

## Parts / build order

- **Part 0 — Corpus first (no code).** Set up the Gmail filters + label; pull
  3–6 months of alerts; inventory senders and alert types into a table in
  `docs/`; sanitize 5–10 fixtures per template. *Everything else is designed
  against this corpus — parsers written before seeing real shapes are fiction.*
- **Part 1 — Skeleton.** Gmail OAuth + poller profile, checkpoint store,
  `ingest_message` (id, sender, received, status: PARSED / LLM_PARSED /
  UNRECOGNIZED / SKIPPED_DUPLICATE) + `ingest_template` tables (Flyway V6),
  label-query discipline test.
- **Part 2 — Parsers + audit.** Tier-1 parsers for the top senders (start with
  the 2–3 covering ~90% of volume); fixture suite; then the **ingestion audit**:
  run over a past month whose truth is already in the DB (manually entered) and
  score extraction accuracy + dedup precision before anything writes.
- **Part 3 — Pipeline + Review UI.** Dedup gates, insert-as-pending, Inbox
  review section, categorize via existing suggest, transfers-at-parse.
- **Part 4 — Trust + fallback.** Graduation counters, masked LLM fallback,
  unrecognized surfacing, weekly-cron runbook + "new template" playbook.

## Testing

- Fixture-corpus unit tests per template (every fixture must parse exactly).
- Masker tests (no unmasked digits reach LLM payloads).
- Dedup: within-email resend, cross-path link candidate, ±1-day boundary,
  transfer classification — table-driven unit tests.
- Idempotency: re-running the poller over the same window inserts 0.
- The **ingestion audit** (Part 2) is the trust gate, like the categorization
  audit before it: no auto-confirm graduation until audit precision on the
  backtest month is ≥ 99% on amounts (amount errors are unacceptable; merchant
  errors are review-fixable).
- Reconciliation suite untouched: email rows excluded like app rows (add the
  regression test that `reconcile_sql.py` skip-count includes them).

## Acceptance

- [ ] Poller runs on demand, processes only the label, checkpoint-resumes, and
      is idempotent (proven by double-run).
- [ ] Top templates parse ≥ audit bar on the backtest month; every failure mode
      is visible (review queue / unrecognized list), nothing silently dropped.
- [ ] A real week of spending captures with zero manual entry for electronic
      transactions; cash entered via app form as before.
- [ ] No duplicate spend across email/app/sheet paths (spot-audit + dedup tests).
- [ ] Card-bill/ATM/own-transfer alerts land as `transfer` (never inflate spend).
- [ ] Review UI shows Inbox section; confirm teaches merchant rules exactly like
      the existing review flow.
- [ ] Privacy: token local-only, masked LLM payloads test-pinned, no raw bodies
      in the DB, VPS has no ingestion code path enabled.
- [ ] Reconciliation gate still passes; suites green.

## Deliberately out

- **SMS ingestion** — richer channel in India but needs a phone-side forwarder
  app; separate project.
- **PDF statement parsing** (monthly statements) — different beast; statements
  could later serve as a *reconciliation oracle* for the email path (sum of
  email rows vs statement total) — noted as the future integrity gate.
- **Account Aggregator / bank APIs** (Setu, Finvu) — the "proper" long-term
  answer in India; revisit when the portfolio phase is done.
- **Auto-categorization changes** — ingestion reuses the existing pipeline
  untouched.
- **Demo/VPS ingestion** — never; demo shows the flow with committed fixtures.

## Open questions (need the user)

1. **Which senders?** List the banks/cards/UPI apps that email alerts today
   (and enable alerts where they're off — some banks default email alerts off in
   favor of SMS). This defines the Part 0 corpus and the Tier-1 parser set.
2. **Gmail OAuth comfort:** requires creating a Google Cloud project with the
   Gmail API enabled (free, personal); the alternative (IMAP app password) is
   weaker on both security and longevity.
3. **Cutover date:** from which month is email the primary electronic-spend
   path (before it: dedup treats app/manual as canonical; after: email is
   canonical and manual entry of electronic spend is discouraged in the UI)?
