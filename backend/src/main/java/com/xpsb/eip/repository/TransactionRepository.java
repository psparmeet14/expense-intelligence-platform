package com.xpsb.eip.repository;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategorySubMonthTotal;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.repository.projection.MonthFlowTotal;
import com.xpsb.eip.repository.projection.MonthTotal;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.repository.projection.SetAsidePayment;
import com.xpsb.eip.repository.projection.SplitRowProjection;
import com.xpsb.eip.repository.projection.SubcategoryTotal;
import com.xpsb.eip.repository.projection.TransactionDetailProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Adapter-out. All summary methods are set-based aggregates returning small
 * projections — the DB does GROUP BY/SUM; meaning is layered on in the service.
 */
public interface TransactionRepository extends JpaRepository<Transaction, UUID> {

    /** Distinct months with data, ascending — the month-picker source. */
    @Query(value = """
            SELECT DISTINCT to_char(txn_date, 'YYYY-MM')
            FROM transactions
            ORDER BY 1
            """, nativeQuery = true)
    List<String> months();

    /**
     * The day the data is logged up to, on or before {@code today} (Phase 13.1 freshness): the
     * latest everyday expense, or the day the owner said nothing was missing ("Nothing since",
     * Phase 13.4) when that is later. Fixed costs ({@link Categories#FIXED}) can be entered ahead and
     * transfers and investments aren't day-to-day spending, so none of them count; nor do
     * future-dated rows. Null when nothing qualifies.
     */
    default LocalDate lastEntryOnOrBefore(LocalDate today) {
        LocalDate expense = lastExpenseOnOrBefore(today, Categories.FIXED);
        LocalDate caughtUp = caughtUpOnOrBefore(today);
        return expense == null || (caughtUp != null && caughtUp.isAfter(expense)) ? caughtUp : expense;
    }

    @Query("SELECT p.caughtUpTo FROM UserProfile p WHERE p.id = 1 AND p.caughtUpTo <= :today")
    LocalDate caughtUpOnOrBefore(@Param("today") LocalDate today);

    @Query("SELECT MAX(t.txnDate) FROM Transaction t WHERE t.txnDate <= :today"
            + " AND t.txnType = 'expense' AND t.category NOT IN :excluded")
    LocalDate lastExpenseOnOrBefore(@Param("today") LocalDate today, @Param("excluded") Collection<String> excluded);

    /**
     * Per-category totals for one month across expense + investment flows.
     * Investment arrives as its own category row; the service decides where
     * each row is allowed to appear (spec: excluded from spend views).
     */
    @Query(value = """
            SELECT category   AS category,
                   SUM(amount) AS total,
                   COUNT(*)    AS txnCount
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') = :month
              AND txn_type IN ('expense', 'investment')
            GROUP BY category
            """, nativeQuery = true)
    List<CategoryTotal> categoryTotalsForMonth(@Param("month") String month);

    /**
     * Per-category totals for a month counting only rows up to and including
     * {@code asOf} — the actual-to-date used for run-rate projection of the
     * in-progress month (spec §5). Pre-filled future rows are excluded, so a
     * variable category's extrapolation isn't inflated by them.
     */
    @Query(value = """
            SELECT category   AS category,
                   SUM(amount) AS total,
                   COUNT(*)    AS txnCount
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') = :month
              AND txn_type IN ('expense', 'investment')
              AND txn_date <= :asOf
            GROUP BY category
            """, nativeQuery = true)
    List<CategoryTotal> categoryTotalsToDate(@Param("month") String month, @Param("asOf") LocalDate asOf);

    /**
     * Per-category totals of one flow between two days, both included: a month up to a day, for the
     * weekly check-in (Phase 13.4 part D).
     */
    @Query(value = """
            SELECT category   AS category,
                   SUM(amount) AS total,
                   COUNT(*)    AS txnCount
            FROM transactions
            WHERE txn_date BETWEEN :from AND :to
              AND txn_type = :txnType
            GROUP BY category
            """, nativeQuery = true)
    List<CategoryTotal> categoryTotalsBetween(@Param("txnType") String txnType, @Param("from") LocalDate from,
                                              @Param("to") LocalDate to);

    /**
     * Spend-only per-category totals for one month. Investment is excluded by
     * the flow filter (spec §1: money moved to assets is not consumption).
     */
    @Query(value = """
            SELECT category   AS category,
                   SUM(amount) AS total,
                   COUNT(*)    AS txnCount
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') = :month
              AND txn_type = 'expense'
            GROUP BY category
            """, nativeQuery = true)
    List<CategoryTotal> expenseTotalsForMonth(@Param("month") String month);

    /**
     * Trend source: one row per (month, flow) across the range; the service
     * pivots these into {month, totalSpent, totalInvested} points.
     */
    @Query(value = """
            SELECT to_char(txn_date, 'YYYY-MM') AS ym,
                   txn_type                     AS flow,
                   SUM(amount)                  AS total
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
              AND txn_type IN ('expense', 'investment')
            GROUP BY 1, 2
            ORDER BY 1
            """, nativeQuery = true)
    List<MonthFlowTotal> monthFlowTotals(@Param("from") String from, @Param("to") String to);

    /**
     * Per-month income SUM across an inclusive month range (Phase 7 advisor). Income is
     * written on the create path but summed nowhere else — the advisor reads month
     * income actuals here, falling back to the profile's monthly_income when absent.
     */
    @Query(value = """
            SELECT to_char(txn_date, 'YYYY-MM') AS ym,
                   SUM(amount)                  AS total
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
              AND txn_type = 'income'
            GROUP BY 1
            ORDER BY 1
            """, nativeQuery = true)
    List<MonthTotal> incomeByMonth(@Param("from") String from, @Param("to") String to);

    /**
     * Per-(month, category, subcategory) EXPENSE totals across an inclusive month range
     * (Phase 7 advisor). The engine maps each to essential/discretionary via
     * category_nature and sums per month for the essential baseline + recap. Subcategory
     * is coalesced to '' so it joins the category_nature default row directly.
     */
    @Query(value = """
            SELECT to_char(txn_date, 'YYYY-MM')  AS ym,
                   category                       AS category,
                   COALESCE(subcategory, '')      AS subcategory,
                   SUM(amount)                    AS total
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
              AND txn_type = 'expense'
            GROUP BY 1, 2, 3
            """, nativeQuery = true)
    List<CategorySubMonthTotal> expenseByNatureInRange(@Param("from") String from, @Param("to") String to);

    /**
     * Per-(month, merchant) expense totals for recurring-spend detection (Phase 7). Reuses
     * the {@link CategoryMonthTotal} projection — {@code getCategory()} carries the merchant.
     * Only rows with a known merchant participate (UPI VPAs / card merchants).
     */
    @Query(value = """
            SELECT to_char(txn_date, 'YYYY-MM') AS ym,
                   merchant                     AS category,
                   SUM(amount)                  AS total
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
              AND txn_type = 'expense'
              AND merchant IS NOT NULL AND merchant <> ''
            GROUP BY 1, 2
            """, nativeQuery = true)
    List<CategoryMonthTotal> merchantMonthlyTotals(@Param("from") String from, @Param("to") String to);

    /**
     * Per-(month, category) totals for one flow across an inclusive month range — the input
     * to category averages (Phase 3.2). One GROUP BY, a projection not row dumps; the service
     * zero-fills the gaps and does the mean/median. Pass {@code txnType='expense'} for the
     * spend categories, {@code 'investment'} for the separated Investment series.
     */
    @Query(value = """
            SELECT to_char(txn_date, 'YYYY-MM') AS ym,
                   category                     AS category,
                   SUM(amount)                  AS total
            FROM transactions
            WHERE to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
              AND txn_type = :txnType
            GROUP BY 1, 2
            """, nativeQuery = true)
    List<CategoryMonthTotal> categoryMonthTotals(@Param("txnType") String txnType,
                                                 @Param("from") String from, @Param("to") String to);

    /**
     * Per-category expense SUM for a specific set of categories across an inclusive month
     * range — the input to sum_categories (Phase 4.1). Categories with no spend in the range
     * are simply absent (the service fills 0.00). Expense flow only, by design: Investment is
     * not summable with consumption, so it is rejected upstream before this runs.
     */
    @Query(value = """
            SELECT category    AS category,
                   SUM(amount) AS total,
                   COUNT(*)    AS txnCount
            FROM transactions
            WHERE txn_type = 'expense'
              AND category IN (:categories)
              AND to_char(txn_date, 'YYYY-MM') BETWEEN :from AND :to
            GROUP BY category
            """, nativeQuery = true)
    List<CategoryTotal> expenseTotalsForCategoriesInRange(@Param("categories") List<String> categories,
                                                          @Param("from") String from, @Param("to") String to);

    /**
     * Row-level drill-down: all rows for one category within [start, end).
     * The half-open date range (not to_char) keeps the predicate sargable so it
     * rides the ix_txn_category (category, txn_date) index. Chronological order.
     */
    @Query(value = """
            SELECT txn_date              AS txnDate,
                   amount                AS amount,
                   txn_type              AS txnType,
                   subcategory           AS subcategory,
                   merchant              AS merchant,
                   description           AS description,
                   categorization_status AS categorizationStatus,
                   txn_id::text          AS txnId,
                   split_status          AS splitStatus
            FROM transactions
            WHERE category = :category
              AND txn_date >= :start
              AND txn_date <  :end
            ORDER BY txn_date
            """, nativeQuery = true)
    List<TransactionDetailProjection> findByCategoryInRange(
            @Param("category") String category,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    /**
     * Same drill-down, restricted to one txn_type. Spend drawers pass 'expense'
     * so the drawer total matches the (expense-only) category breakdown; the
     * Investment row can later pass 'investment'. Still rides ix_txn_category.
     */
    @Query(value = """
            SELECT txn_date              AS txnDate,
                   amount                AS amount,
                   txn_type              AS txnType,
                   subcategory           AS subcategory,
                   merchant              AS merchant,
                   description           AS description,
                   categorization_status AS categorizationStatus,
                   txn_id::text          AS txnId,
                   split_status          AS splitStatus
            FROM transactions
            WHERE category = :category
              AND txn_type = :txnType
              AND txn_date >= :start
              AND txn_date <  :end
            ORDER BY txn_date
            """, nativeQuery = true)
    List<TransactionDetailProjection> findByCategoryAndTypeInRange(
            @Param("category") String category,
            @Param("txnType") String txnType,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    /**
     * Review-queue drill-down: same as {@link #findByCategoryInRange} but restricted to a
     * {@code categorization_status} (e.g. PENDING_REVIEW) — the headless review query (§8).
     */
    @Query(value = """
            SELECT txn_date              AS txnDate,
                   amount                AS amount,
                   txn_type              AS txnType,
                   subcategory           AS subcategory,
                   merchant              AS merchant,
                   description           AS description,
                   categorization_status AS categorizationStatus,
                   txn_id::text          AS txnId,
                   split_status          AS splitStatus
            FROM transactions
            WHERE category = :category
              AND categorization_status = :status
              AND txn_date >= :start
              AND txn_date <  :end
            ORDER BY txn_date
            """, nativeQuery = true)
    List<TransactionDetailProjection> findByCategoryAndStatusInRange(
            @Param("category") String category,
            @Param("status") String status,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    /** Same review query, additionally restricted to one txn_type. */
    @Query(value = """
            SELECT txn_date              AS txnDate,
                   amount                AS amount,
                   txn_type              AS txnType,
                   subcategory           AS subcategory,
                   merchant              AS merchant,
                   description           AS description,
                   categorization_status AS categorizationStatus,
                   txn_id::text          AS txnId,
                   split_status          AS splitStatus
            FROM transactions
            WHERE category = :category
              AND txn_type = :txnType
              AND categorization_status = :status
              AND txn_date >= :start
              AND txn_date <  :end
            ORDER BY txn_date
            """, nativeQuery = true)
    List<TransactionDetailProjection> findByCategoryAndTypeAndStatusInRange(
            @Param("category") String category,
            @Param("txnType") String txnType,
            @Param("status") String status,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    /**
     * Blind-audit source: every labelled expense row, deterministically ordered.
     * Read-only — the audit predicts {@code description → category} and never writes.
     * Loads only the three audited columns.
     */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   description  AS description,
                   category     AS category
            FROM transactions
            WHERE txn_type = 'expense'
            ORDER BY txn_date, txn_id
            """, nativeQuery = true)
    List<AuditRowProjection> findExpenseRowsForAudit();

    /** Same, capped at {@code limit} rows — the {@code --limit N} smoke-test path. */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   description  AS description,
                   category     AS category
            FROM transactions
            WHERE txn_type = 'expense'
            ORDER BY txn_date, txn_id
            LIMIT :limit
            """, nativeQuery = true)
    List<AuditRowProjection> findExpenseRowsForAudit(@Param("limit") int limit);

    /**
     * Enrich-batch source. Default ({@code refresh=false}) picks only rows not yet
     * categorized or flagged for review — the {@code load.py}-style idempotent contract.
     * Keyed on {@code categorization_status}, not merchant: merchant is optional for this
     * dataset, so an auto-confirmed row can legitimately have none. {@code refresh=true}
     * re-runs everything after a prompt/model/rule change — but HUMAN_CONFIRMED rows are
     * excluded under BOTH modes (human &gt; model, always; Task 3 invariant 2).
     *
     * <p>Scope: {@code expense} + {@code investment} only. Transfers (CC settlements,
     * ATM cash) are money-movement excluded from every spend view — a merchant/subcategory
     * on them is meaningless — and income isn't consumption. Both have real taxonomies
     * (expense categories; Investment's SIP/Stocks/Gold/…), so both are worth splitting.
     */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   description  AS description,
                   category     AS category
            FROM transactions
            WHERE txn_type IN ('expense', 'investment')
              AND categorization_status IS DISTINCT FROM 'HUMAN_CONFIRMED'
              AND (:refresh = true
                   OR categorization_status IS NULL
                   OR categorization_status = 'PENDING_REVIEW')
            ORDER BY txn_date, txn_id
            """, nativeQuery = true)
    List<AuditRowProjection> findRowsToEnrich(@Param("refresh") boolean refresh);

    /** Same, capped at {@code limit} rows — the {@code --limit N} sample path. */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   description  AS description,
                   category     AS category
            FROM transactions
            WHERE txn_type IN ('expense', 'investment')
              AND categorization_status IS DISTINCT FROM 'HUMAN_CONFIRMED'
              AND (:refresh = true
                   OR categorization_status IS NULL
                   OR categorization_status = 'PENDING_REVIEW')
            ORDER BY txn_date, txn_id
            LIMIT :limit
            """, nativeQuery = true)
    List<AuditRowProjection> findRowsToEnrich(@Param("refresh") boolean refresh, @Param("limit") int limit);

    /**
     * Write one row's enrichment. Native UPDATE keyed on the id — the trusted category
     * and the row-origin source/status/confidence are never touched, only the
     * categorization_* provenance + merchant/subcategory. Belt-and-braces guard: never
     * writes over a HUMAN_CONFIRMED row even if one slipped past the batch filter, and
     * bumps {@code version} so entity-based readers see the optimistic-lock change.
     */
    @Transactional
    @Modifying
    @Query(value = """
            UPDATE transactions
               SET merchant                  = :merchant,
                   subcategory               = :subcategory,
                   categorization_source     = :source,
                   categorization_confidence = :confidence,
                   categorization_status     = :status,
                   version                   = version + 1,
                   updated_at                = now()
             WHERE txn_id = CAST(:txnId AS uuid)
               AND categorization_status IS DISTINCT FROM 'HUMAN_CONFIRMED'
            """, nativeQuery = true)
    int updateEnrichment(@Param("txnId") String txnId,
                         @Param("merchant") String merchant,
                         @Param("subcategory") String subcategory,
                         @Param("source") String source,
                         @Param("confidence") BigDecimal confidence,
                         @Param("status") String status);

    /**
     * Subcategory split within one (month, category) — Phase 2.5. The CASE implements
     * the ONE trust boundary the gate/review flow already defined: only
     * AUTO_CONFIRMED/HUMAN_CONFIRMED labels count under their name; pending/rejected/
     * never-enriched rows keep their AMOUNTS but bucket to NULL ("(uncategorized)").
     * Money is never dropped, only re-bucketed — the split always sums to the
     * category total.
     */
    @Query(value = """
            SELECT CASE WHEN categorization_status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
                        THEN subcategory END AS subcategory,
                   SUM(amount)               AS total,
                   COUNT(*)                  AS txnCount
            FROM transactions
            WHERE category = :category
              AND to_char(txn_date, 'YYYY-MM') = :month
            GROUP BY 1
            """, nativeQuery = true)
    List<SubcategoryTotal> subcategoryTotalsForMonth(@Param("month") String month,
                                                     @Param("category") String category);

    /** Same split, restricted to one txn_type (spend drawers pass 'expense'). */
    @Query(value = """
            SELECT CASE WHEN categorization_status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
                        THEN subcategory END AS subcategory,
                   SUM(amount)               AS total,
                   COUNT(*)                  AS txnCount
            FROM transactions
            WHERE category = :category
              AND txn_type = :txnType
              AND to_char(txn_date, 'YYYY-MM') = :month
            GROUP BY 1
            """, nativeQuery = true)
    List<SubcategoryTotal> subcategoryTotalsForMonth(@Param("month") String month,
                                                     @Param("category") String category,
                                                     @Param("txnType") String txnType);

    /**
     * Create an app-entered transaction (Phase 3). App rows are HUMAN_CONFIRMED by
     * definition (the human chose the category at entry) with {@code source='app'} and
     * {@code raw_ref='app:'||id} — never colliding with the loader's {@code import:...}
     * scheme, and ignored by reconciliation + {@code --replace-month} (both scoped to
     * {@code source='import'}). Native INSERT because the entity is deliberately immutable
     * for trusted fields. Returns 0 when an entry with this id is already there (Phase 13.4).
     */
    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO transactions
                (txn_id, txn_date, amount, currency, txn_type, category, subcategory, merchant,
                 description, account, source, status, confidence,
                 categorization_source, categorization_confidence, categorization_status,
                 raw_ref, split_status, version)
            VALUES
                (CAST(:txnId AS uuid), :txnDate, :amount, 'INR', :txnType, :category, :subcategory, :merchant,
                 :description, NULL, 'app', 'confirmed', 1.00,
                 :categorizationSource, 1.00, 'HUMAN_CONFIRMED',
                 :rawRef, :splitStatus, 0)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertAppTransaction(@Param("txnId") String txnId,
                              @Param("txnDate") LocalDate txnDate,
                              @Param("amount") BigDecimal amount,
                              @Param("txnType") String txnType,
                              @Param("category") String category,
                              @Param("subcategory") String subcategory,
                              @Param("merchant") String merchant,
                              @Param("description") String description,
                              @Param("categorizationSource") String categorizationSource,
                              @Param("rawRef") String rawRef,
                              @Param("splitStatus") String splitStatus);

    /**
     * Everything that waits for review: every PENDING_REVIEW row across all months and
     * categories, newest first. Exposes id + version — the write path's addressing needs
     * them (unlike the drill-down, which deliberately hides ids).
     */
    @Query(value = """
            SELECT txn_id::text               AS txnId,
                   version                    AS version,
                   txn_date                   AS txnDate,
                   amount                     AS amount,
                   description                AS description,
                   category                   AS category,
                   merchant                   AS merchant,
                   subcategory                AS subcategory,
                   categorization_confidence  AS confidence
            FROM transactions
            WHERE categorization_status = 'PENDING_REVIEW'
            ORDER BY txn_date DESC, created_at DESC, txn_id
            """, nativeQuery = true)
    List<ReviewQueueProjection> findReviewQueue();

    /**
     * Rows the split batch may examine (Phase 5). Default: never examined
     * ({@code split_status IS NULL}). {@code --refresh} additionally re-examines MACHINE
     * verdicts (NOT_SPLITTABLE / AUTO_CONFIRMED / PENDING_REVIEW) — but never the human
     * ones (HUMAN_CONFIRMED / REJECTED), same human&gt;model rule as enrich. The Java-side
     * shape pre-filter runs after this fetch, so there is exactly ONE regex implementation.
     */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   version      AS version,
                   description  AS description,
                   amount       AS amount,
                   category     AS category
            FROM transactions
            WHERE txn_type IN ('expense', 'investment')
              AND (split_status IS NULL
                   OR (:refresh = true
                       AND split_status IN ('NOT_SPLITTABLE', 'AUTO_CONFIRMED', 'PENDING_REVIEW')))
            ORDER BY txn_date, txn_id
            """, nativeQuery = true)
    List<SplitRowProjection> findRowsToSplit(@Param("refresh") boolean refresh);

    /**
     * Bulk pre-filter verdict: rows whose description is single-item shaped never reach the
     * LLM. Scoped to {@code split_status IS NULL} so re-runs don't churn versions on rows
     * already marked.
     */
    @Modifying
    @Query(value = """
            UPDATE transactions
            SET split_status = 'NOT_SPLITTABLE', version = version + 1, updated_at = now()
            WHERE txn_id::text IN (:ids) AND split_status IS NULL
            """, nativeQuery = true)
    int markNotSplittable(@Param("ids") List<String> ids);

    /**
     * The ONE parent write the split flow performs (plus lock-honest version bump). 0 rows: the entry
     * changed or went since the batch read it, so its verdict is about something that's no longer there.
     */
    @Modifying
    @Query(value = """
            UPDATE transactions
            SET split_status = :status, version = version + 1, updated_at = now()
            WHERE txn_id = CAST(:txnId AS uuid) AND version = :version
            """, nativeQuery = true)
    int updateSplitStatus(@Param("txnId") String txnId, @Param("version") long version, @Param("status") String status);

    /** Split-review queue (Phase 5): parents awaiting a human decision, oldest first. */
    @Query(value = """
            SELECT txn_id::text AS txnId,
                   version      AS version,
                   txn_date     AS txnDate,
                   amount       AS amount,
                   description  AS description,
                   category     AS category,
                   merchant     AS merchant,
                   subcategory  AS subcategory,
                   NULL         AS confidence
            FROM transactions
            WHERE split_status = 'PENDING_REVIEW'
            ORDER BY txn_date, txn_id
            """, nativeQuery = true)
    List<ReviewQueueProjection> findSplitReviewQueue();

    /**
     * Expenses paid from a set-aside (Phase 13.3), dated on or before {@code today}, in the order
     * they draw the balance down: by date, then by when they were recorded.
     */
    @Query(value = """
            SELECT txn_id       AS txnId,
                   set_aside_id AS setAsideId,
                   txn_date     AS txnDate,
                   category     AS category,
                   amount       AS amount
            FROM transactions
            WHERE set_aside_id IS NOT NULL
              AND txn_type = 'expense'
              AND txn_date <= :today
            ORDER BY txn_date, created_at, txn_id
            """, nativeQuery = true)
    List<SetAsidePayment> setAsidePayments(@Param("today") LocalDate today);

    /** Mark an entry as paid from a set-aside, or from the month again (null) — Phase 13.3. */
    @Modifying
    @Query(value = "UPDATE transactions SET set_aside_id = :setAsideId, version = version + 1, updated_at = now()"
            + " WHERE txn_id = CAST(:txnId AS uuid)", nativeQuery = true)
    int assignSetAside(@Param("txnId") String txnId, @Param("setAsideId") Long setAsideId);

    // ----------------------------------------------------------------- change and delete (Phase 13.4)
    // Each names the version the form read: 0 rows means the entry changed meanwhile. Only an entry
    // made in the app can change its trusted fields; an imported one belongs to the spreadsheet.

    /** Rewrite an app entry. Direct SQL, because the entity has no setters for the trusted fields. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE transactions
               SET txn_date = :txnDate, amount = :amount, txn_type = :txnType, category = :category,
                   subcategory = :subcategory, merchant = :merchant, description = :description,
                   categorization_source = :categorizationSource, categorization_confidence = 1.00,
                   categorization_status = 'HUMAN_CONFIRMED', split_status = :splitStatus,
                   set_aside_id = :setAsideId, version = version + 1, updated_at = now()
             WHERE txn_id = CAST(:txnId AS uuid) AND version = :version AND source = 'app'
            """, nativeQuery = true)
    int updateAppTransaction(@Param("txnId") String txnId, @Param("version") long version,
                             @Param("txnDate") LocalDate txnDate, @Param("amount") BigDecimal amount,
                             @Param("txnType") String txnType, @Param("category") String category,
                             @Param("subcategory") String subcategory, @Param("merchant") String merchant,
                             @Param("description") String description,
                             @Param("categorizationSource") String categorizationSource,
                             @Param("splitStatus") String splitStatus, @Param("setAsideId") Long setAsideId);

    /** Delete an app entry; its split items go with it (ON DELETE CASCADE). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM transactions WHERE txn_id = CAST(:txnId AS uuid) AND version = :version AND source = 'app'",
            nativeQuery = true)
    int deleteAppTransaction(@Param("txnId") String txnId, @Param("version") long version);

    @Modifying
    @Query(value = "INSERT INTO deleted_entry (txn_id) VALUES (CAST(:txnId AS uuid)) ON CONFLICT DO NOTHING", nativeQuery = true)
    void rememberDeleted(@Param("txnId") String txnId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM deleted_entry WHERE txn_id = CAST(:txnId AS uuid))", nativeQuery = true)
    boolean wasDeleted(@Param("txnId") String txnId);

    /** The owner chose the subcategory: any entry, and no longer waiting for review. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE transactions
               SET subcategory = :subcategory, categorization_source = 'HUMAN', categorization_confidence = 1.00,
                   categorization_status = 'HUMAN_CONFIRMED', version = version + 1, updated_at = now()
             WHERE txn_id = CAST(:txnId AS uuid) AND version = :version
            """, nativeQuery = true)
    int chooseSubcategory(@Param("txnId") String txnId, @Param("version") long version,
                          @Param("subcategory") String subcategory);

    /**
     * The owner took the suggestion without checking it: no longer waiting, and still on record as
     * the model's, with the confidence it had.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE transactions
               SET categorization_status = 'AUTO_CONFIRMED', version = version + 1, updated_at = now()
             WHERE txn_id = CAST(:txnId AS uuid) AND version = :version
            """, nativeQuery = true)
    int acceptSuggestion(@Param("txnId") String txnId, @Param("version") long version);

    /** The owner changed one of the split's items, so the split batch must leave it alone from now on. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE transactions SET split_status = 'HUMAN_CONFIRMED', version = version + 1, updated_at = now()
             WHERE txn_id = CAST(:txnId AS uuid) AND version = :version
            """, nativeQuery = true)
    int ownSplit(@Param("txnId") String txnId, @Param("version") long version);
}
