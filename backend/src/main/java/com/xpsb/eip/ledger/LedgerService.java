package com.xpsb.eip.ledger;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.service.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phase 11 ledger: every recorded line, newest first. A line is an unsplit entry or one item of
 * a confirmed split (Phase 5) — split items replace their entry, never sit beside it. A split is
 * only confirmed when its items sum exactly to the entry, so day totals here equal the
 * parent-based totals of every other view.
 */
@Service
@Transactional(readOnly = true)
public class LedgerService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_QUERY_LENGTH = 100;

    /** The lines view. A parent stands in for itself unless it has a confirmed split with items. */
    static final String LINES = """
            WITH lines AS (
                SELECT t.txn_id, NULL::bigint AS item_id, t.txn_date, t.description AS label,
                       t.amount, t.txn_type, t.category, t.subcategory, t.merchant,
                       FALSE AS split_item, NULL::text AS entry, t.set_aside_id, sa.name AS set_aside_name,
                       t.source = 'app' AS app, t.created_at,
                       CASE WHEN t.categorization_status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
                            THEN t.subcategory END AS known_subcategory
                FROM transactions t
                LEFT JOIN set_aside sa ON sa.id = t.set_aside_id
                WHERE NOT (COALESCE(t.split_status, '') IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
                           AND EXISTS (SELECT 1 FROM transaction_items i
                                       WHERE i.txn_id = t.txn_id
                                         AND i.status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')))
                UNION ALL
                SELECT t.txn_id, i.item_id, t.txn_date, i.label,
                       i.amount, t.txn_type, t.category, COALESCE(i.subcategory, t.subcategory), t.merchant,
                       TRUE, t.description, t.set_aside_id, sa.name, t.source = 'app', t.created_at, i.subcategory
                FROM transaction_items i
                JOIN transactions t ON t.txn_id = i.txn_id
                LEFT JOIN set_aside sa ON sa.id = t.set_aside_id
                WHERE t.split_status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
                  AND i.status IN ('AUTO_CONFIRMED', 'HUMAN_CONFIRMED')
            )
            """;

    /** "fuel (260)" → "fuel" when the parenthesised number is the line's own amount. */
    private static final Pattern TRAILING_AMOUNT = Pattern.compile("^(.*\\S)\\s*\\(\\s*([\\d,]+(?:\\.\\d+)?)\\s*\\)$");

    private final NamedParameterJdbcTemplate jdbc;

    public LedgerService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Query(Integer page, Integer size, YearMonth month, String category, String q) {}

    /**
     * {@code setAsideId}/{@code setAsideName} (Phase 13.3): the set-aside the whole entry was paid
     * from, or null. {@code itemId} is the split item's, null for an unsplit entry, and {@code app}
     * says the entry was made in the app, so all of it can be changed (Phase 13.4).
     */
    public record Line(String id, UUID txnId, LocalDate date, String label, BigDecimal amount, String txnType,
                       String category, String subcategory, String merchant, boolean splitItem, String entry,
                       Long setAsideId, String setAsideName, Long itemId, boolean app) {}

    /** Totals cover every line matching the filters; {@code dayTotals} the days on this page. */
    public record Page(int page, int size, boolean hasMore, long count, BigDecimal totalSpent,
                       BigDecimal totalInvested, Map<LocalDate, BigDecimal> dayTotals, List<Line> lines) {}

    public Page page(Query query) {
        int page = query.page() == null ? 0 : query.page();
        int size = query.size() == null ? DEFAULT_PAGE_SIZE : query.size();
        if (page < 0) {
            throw new BadRequestException("page must be 0 or more");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String category = blankToNull(query.category());
        if (category != null && !Categories.isValid(category)) {
            throw new BadRequestException("unknown category '" + category + "'");
        }
        String q = blankToNull(query.q());
        if (q != null && q.length() > MAX_QUERY_LENGTH) {
            throw new BadRequestException("search text longer than " + MAX_QUERY_LENGTH + " characters");
        }

        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = where(query.month(), category, q, params);

        params.addValue("limit", size + 1).addValue("offset", (long) page * size);
        List<Line> rows = jdbc.query(LINES + "SELECT * FROM lines" + where
                + " ORDER BY txn_date DESC, category, txn_id, item_id NULLS FIRST LIMIT :limit OFFSET :offset",
                params, (rs, i) -> {
                    UUID txnId = rs.getObject("txn_id", UUID.class);
                    long itemId = rs.getLong("item_id");
                    boolean item = !rs.wasNull();
                    BigDecimal amount = rs.getBigDecimal("amount");
                    String lineCategory = rs.getString("category");
                    return new Line(item ? "i" + itemId : txnId.toString(), txnId,
                            rs.getObject("txn_date", LocalDate.class),
                            displayLabel(rs.getString("label"), amount, lineCategory), amount,
                            rs.getString("txn_type"), lineCategory, rs.getString("subcategory"),
                            rs.getString("merchant"), item, rs.getString("entry"),
                            rs.getObject("set_aside_id", Long.class), rs.getString("set_aside_name"),
                            item ? itemId : null, rs.getBoolean("app"));
                });
        boolean hasMore = rows.size() > size;
        List<Line> lines = hasMore ? rows.subList(0, size) : rows;

        Map<String, Object> totals = jdbc.queryForMap(LINES + """
                SELECT count(*) AS n,
                       COALESCE(sum(amount) FILTER (WHERE txn_type = 'expense'), 0) AS spent,
                       COALESCE(sum(amount) FILTER (WHERE txn_type = 'investment'), 0) AS invested
                FROM lines""" + where, params);

        return new Page(page, size, hasMore, ((Number) totals.get("n")).longValue(),
                (BigDecimal) totals.get("spent"), (BigDecimal) totals.get("invested"),
                dayTotals(lines, where, params), lines);
    }

    /** Spent per day for the days on this page — the whole day, even if the page cuts it. */
    private Map<LocalDate, BigDecimal> dayTotals(List<Line> lines, String where, MapSqlParameterSource params) {
        Map<LocalDate, BigDecimal> out = new LinkedHashMap<>();
        if (lines.isEmpty()) {
            return out;
        }
        lines.forEach(l -> out.putIfAbsent(l.date(), BigDecimal.ZERO.setScale(2)));
        params.addValue("days", out.keySet().stream().map(Date::valueOf).toList());
        String and = where.isEmpty() ? " WHERE " : where + " AND ";
        jdbc.query(LINES + "SELECT txn_date, sum(amount) AS spent FROM lines" + and
                        + "txn_type = 'expense' AND txn_date IN (:days) GROUP BY txn_date", params,
                rs -> {
                    out.put(rs.getObject("txn_date", LocalDate.class), rs.getBigDecimal("spent"));
                });
        return out;
    }

    private static String where(YearMonth month, String category, String q, MapSqlParameterSource params) {
        List<String> clauses = new ArrayList<>();
        if (month != null) {
            clauses.add("txn_date BETWEEN :from AND :to");
            params.addValue("from", Date.valueOf(month.atDay(1))).addValue("to", Date.valueOf(month.atEndOfMonth()));
        }
        if (category != null) {
            clauses.add("category = :category");
            params.addValue("category", category);
        }
        if (q != null) {
            // What was bought: the line's own label (not the entry it was split from), or the
            // merchant of an unsplit entry — a split item inherits its entry's merchant, which may
            // name another item (a café's name on the cookies bought alongside). Not category or
            // subcategory text: "coffee" must not pull in every tea filed under Cafe/Coffee.
            clauses.add("(label ILIKE :q ESCAPE '\\' OR (NOT split_item AND merchant ILIKE :q ESCAPE '\\'))");
            params.addValue("q", "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        return clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses);
    }

    public static String displayLabel(String label, BigDecimal amount, String category) {
        if (label == null || label.isBlank()) {
            return category;
        }
        String s = label.strip();
        Matcher m = TRAILING_AMOUNT.matcher(s);
        if (m.matches() && new BigDecimal(m.group(2).replace(",", "")).compareTo(amount) == 0) {
            return m.group(1);
        }
        return s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
