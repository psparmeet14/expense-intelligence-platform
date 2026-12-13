package com.xpsb.eip.service.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Phase 13.1: when is the data "behind", and what date are current-month figures as of? */
class FreshnessTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @Test
    void entryToday_isCurrent() {
        Freshness f = Freshness.of(TODAY, TODAY);

        assertThat(f.behindDays()).isZero();
        assertThat(f.behind()).isFalse();
        assertThat(f.asOf()).isEqualTo(TODAY);
    }

    @Test
    void lastEntryYesterday_stillCurrent_aQuietDayIsNormal() {
        Freshness f = Freshness.of(TODAY, TODAY.minusDays(1));

        assertThat(f.behindDays()).isEqualTo(1);
        assertThat(f.behind()).isFalse();
        assertThat(f.asOf()).isEqualTo(TODAY);
    }

    @Test
    void twoDaysWithoutAnEntry_isBehind_andFiguresAreAsOfTheLastEntry() {
        Freshness f = Freshness.of(TODAY, TODAY.minusDays(2));

        assertThat(f.behindDays()).isEqualTo(2);
        assertThat(f.behind()).isTrue();
        assertThat(f.asOf()).isEqualTo(TODAY.minusDays(2));
    }

    @Test
    void eightDaysBehind() {
        Freshness f = Freshness.of(TODAY, LocalDate.of(2026, 12, 5));

        assertThat(f.lastEntry()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(f.behindDays()).isEqualTo(8);
        assertThat(f.behind()).isTrue();
        assertThat(f.asOf()).isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    void nothingRecorded_isNotBehind() {
        Freshness f = Freshness.of(TODAY, null);

        assertThat(f.lastEntry()).isNull();
        assertThat(f.behindDays()).isNull();
        assertThat(f.behind()).isFalse();
        assertThat(f.asOf()).isEqualTo(TODAY);
    }
}
