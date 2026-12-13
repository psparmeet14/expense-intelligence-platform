package com.xpsb.eip.service;

import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The shared "typical month": per-category medians of the last 6 complete months (invented figures). */
class TypicalSpendTest {

    private static final YearMonth DEC = YearMonth.of(2026, 12);

    @Test
    void medianPerCategory_monthsWithoutSpendCountZero_currentMonthExcluded() {
        TransactionRepository txns = mock(TransactionRepository.class);
        when(txns.months()).thenReturn(List.of("2026-05", "2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12"));
        when(txns.categoryMonthTotals("expense", "2026-06", "2026-11")).thenReturn(List.of(
                row("2026-06", "Eat Out/Order", 6000), row("2026-07", "Eat Out/Order", 6400),
                row("2026-08", "Eat Out/Order", 5800), row("2026-09", "Eat Out/Order", 9000),
                row("2026-10", "Eat Out/Order", 6200), row("2026-11", "Eat Out/Order", 6300),
                row("2026-09", "Shopping & Salon", 40000)));   // one big month, five empty ones

        Map<String, BigDecimal> m = TypicalSpend.medians(txns, "expense", DEC);

        assertThat(m).containsOnlyKeys("Eat Out/Order", "Shopping & Salon");
        assertThat(m.get("Eat Out/Order")).isEqualByComparingTo("6250");   // (6200 + 6300) / 2
        assertThat(m.get("Shopping & Salon")).isEqualByComparingTo("0");   // a one-off isn't typical
    }

    @Test
    void noCompleteMonthWithData_isNull() {
        TransactionRepository txns = mock(TransactionRepository.class);
        when(txns.months()).thenReturn(List.of("2026-12"));

        assertThat(TypicalSpend.medians(txns, "expense", DEC)).isNull();
    }

    @Test
    void median_ofEvenAndOddCounts() {
        assertThat(TypicalSpend.median(List.of(bd(1), bd(2), bd(10)))).isEqualByComparingTo("2");
        assertThat(TypicalSpend.median(List.of(bd(1), bd(2), bd(4), bd(10)))).isEqualByComparingTo("3");
    }

    private static BigDecimal bd(long v) {
        return BigDecimal.valueOf(v);
    }

    private record Row(String getYm, String getCategory, BigDecimal getTotal) implements CategoryMonthTotal {}

    private static CategoryMonthTotal row(String ym, String category, long total) {
        return new Row(ym, category, BigDecimal.valueOf(total).setScale(2));
    }
}
