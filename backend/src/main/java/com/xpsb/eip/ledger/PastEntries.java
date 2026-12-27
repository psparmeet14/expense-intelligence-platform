package com.xpsb.eip.ledger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What earlier entries say about the next one (Phase 13.4), from the lines Activity shows, so the
 * items of a split count one by one.
 *
 * <ul>
 *   <li><b>Usuals</b>: expenses logged at least {@value #USUAL_TIMES} times in the last
 *       {@value #USUAL_DAYS} days, most frequent first, each with its most common amount (the latest
 *       on a tie).</li>
 *   <li><b>Same as last time</b>: the category of the latest expense with the same words.</li>
 * </ul>
 * "The same words" ignores case, spacing and a trailing "(37)". A subcategory is passed on only once
 * it's confirmed, so a guess nobody has checked doesn't spread.
 */
@Service
@Transactional(readOnly = true)
public class PastEntries {

    static final int USUAL_DAYS = 60;
    static final int USUAL_TIMES = 3;
    static final int USUAL_MAX = 6;

    private static final String EXPENSES = LedgerService.LINES + """
            SELECT label, amount, category, known_subcategory FROM lines
            WHERE txn_type = 'expense' AND btrim(COALESCE(label, '')) <> ''""";
    private static final String NEWEST_FIRST = " ORDER BY txn_date DESC, created_at DESC, item_id";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public PastEntries(NamedParameterJdbcTemplate jdbc) {
        this(jdbc, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public PastEntries(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** One tap fills the form with this. {@code subcategory} is null when none was confirmed. */
    public record Usual(String label, BigDecimal amount, String category, String subcategory) {}

    /** Where the same words went last time. */
    public record Choice(String category, String subcategory) {}

    private record Past(String label, BigDecimal amount, String category, String subcategory) {}

    public List<Usual> usuals() {
        LocalDate today = LocalDate.now(clock);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", Date.valueOf(today.minusDays(USUAL_DAYS - 1L))).addValue("to", Date.valueOf(today));
        Map<String, List<Past>> byWords = new LinkedHashMap<>();   // newest first, within and across
        for (Past p : query(" AND txn_date BETWEEN :from AND :to" + NEWEST_FIRST, params)) {
            byWords.computeIfAbsent(words(p.label()), k -> new ArrayList<>()).add(p);
        }
        return byWords.values().stream()
                .filter(same -> same.size() >= USUAL_TIMES)
                .sorted(Comparator.comparing((List<Past> same) -> same.size()).reversed())
                .limit(USUAL_MAX)
                .map(same -> {
                    Choice last = choice(same);
                    return new Usual(same.get(0).label(), commonAmount(same), last.category(), last.subcategory());
                })
                .toList();
    }

    public Optional<Choice> lastLike(String description) {
        if (description == null || description.isBlank()) {
            return Optional.empty();
        }
        String words = words(description);
        List<Past> same = query(" AND " + WORDS_SQL + " = :words" + NEWEST_FIRST + " LIMIT 50",
                new MapSqlParameterSource("words", words));
        return same.isEmpty() ? Optional.empty() : Optional.of(choice(same));
    }

    // ----------------------------------------------------------------- helpers

    private static final String AMOUNT_AT_END = "\\s*\\(\\s*[0-9][0-9.,]*\\s*\\)$";
    /** {@link #words} in SQL. */
    private static final String WORDS_SQL = "btrim(lower(regexp_replace(regexp_replace(btrim(label), '"
            + AMOUNT_AT_END + "', ''), '\\s+', ' ', 'g')))";

    /** What makes two labels "the same words". */
    public static String words(String label) {
        return label.strip().replaceFirst(AMOUNT_AT_END, "").replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    private List<Past> query(String rest, MapSqlParameterSource params) {
        return jdbc.query(EXPENSES + rest, params, (rs, i) -> {
            BigDecimal amount = rs.getBigDecimal("amount");
            String category = rs.getString("category");
            return new Past(LedgerService.displayLabel(rs.getString("label"), amount, category), amount, category,
                    rs.getString("known_subcategory"));
        });
    }

    /** The latest line's category, with the latest confirmed subcategory given to it in that category. */
    private static Choice choice(List<Past> newestFirst) {
        String category = newestFirst.get(0).category();
        String subcategory = newestFirst.stream().filter(p -> p.category().equals(category))
                .map(Past::subcategory).filter(Objects::nonNull).findFirst().orElse(null);
        return new Choice(category, subcategory);
    }

    private static BigDecimal commonAmount(List<Past> newestFirst) {
        Map<BigDecimal, Integer> times = new LinkedHashMap<>();   // newest first, so a tie keeps the latest
        newestFirst.forEach(p -> times.merge(p.amount(), 1, Integer::sum));
        int most = times.values().stream().max(Integer::compare).orElseThrow();
        return times.entrySet().stream().filter(e -> e.getValue() == most).findFirst().orElseThrow().getKey();
    }
}
