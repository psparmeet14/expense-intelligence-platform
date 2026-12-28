package com.xpsb.eip.checkin;

import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.SalaryRepository;
import com.xpsb.eip.repository.SetAsideAmountRepository;
import com.xpsb.eip.repository.SetAsideRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.salary.SalaryMonthService;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The check-in and the wrap-up (Phase 13.4 part D), with the real services on real Postgres. All
 * figures invented; each test rolls back.
 * <pre>
 *  salary 1,00,000; the plan began in October:
 *  commitments  Rent 12,000 · Home 15,000 · Investment 20,000 · Utilities 2,000 · Bills 3,000 = 52,000
 *  set-asides   Phone 4,000 · Festivals 3,000 = 7,000      flexible 41,000
 *  May–October  every month: Groceries 6,000 · Eat Out 9,000 · Transport 3,000 · Shopping 4,500, and the
 *               commitments in full
 *  a usual week of November (× 7/30): Groceries 1,400 · Eat Out 2,100 · Transport 700 · Shopping 1,050
 * </pre>
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class CheckInIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    /** The check-in is for Monday the 9th to Sunday the 15th. */
    private static final LocalDate MON_16_NOV = LocalDate.of(2026, 11, 16);
    private static final LocalDate MON_9_NOV = LocalDate.of(2026, 11, 9);
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final String EATING_OUT = "Eat Out/Order";
    private static final String SHOPPING = "Shopping & Salon";
    private static final AtomicInteger REF = new AtomicInteger();

    @Autowired private TransactionRepository transactions;
    @Autowired private CategoryBudgetRepository budgets;
    @Autowired private UserProfileRepository profiles;
    @Autowired private SalaryRepository salaries;
    @Autowired private SetAsideRepository setAsides;
    @Autowired private SetAsideAmountRepository setAsideAmounts;
    @Autowired private DataSource dataSource;
    @Autowired private jakarta.persistence.EntityManager entities;

    private JdbcTemplate jdbc;
    private Long phone;

    /** The app as it is on one day. */
    private record App(CheckInService checkIns, WrapUpService wrapUps, FlexibleMoneyService flexible,
                       SalaryMonthService salaryMonths) {
        CheckInService.Week week() {
            return checkIns.card().week();
        }
    }

    private App on(LocalDate day) {
        entities.clear();   // the profile row is changed by SQL below
        Clock clock = Clock.fixed(day.atTime(9, 0).atZone(IST).toInstant(), IST);
        SetAsideService aside = new SetAsideService(setAsides, setAsideAmounts, transactions, clock);
        SalaryService salary = new SalaryService(salaries, transactions, clock);
        FlexibleMoneyService flexible = new FlexibleMoneyService(salary, transactions, budgets, profiles, aside, clock);
        SummaryService summary = new SummaryService(transactions, budgets, aside, clock);
        SalaryMonthService months = new SalaryMonthService(salary, transactions, profiles, flexible, aside, clock);
        WrapUpService wrapUps = new WrapUpService(transactions, months, flexible, aside, summary, clock);
        return new App(new CheckInService(transactions, profiles, flexible, summary, wrapUps, clock), wrapUps, flexible, months);
    }

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM category_budget");
        String[][] plan = {{"Rent", "12000"}, {"Home", "15000"}, {"Investment", "20000"}, {"Utilities", "2000"}, {"Bills", "3000"},
                {EATING_OUT, "10000"}, {"Groceries", "7000"}, {SHOPPING, "6500"}, {"Transport", "4000"}};
        for (String[] b : plan) {
            jdbc.update("INSERT INTO category_budget (category, monthly_budget, currency, effective_from) "
                    + "VALUES (?, ?::numeric, 'INR', '2026-05-01')", b[0], b[1]);
        }
        jdbc.update("INSERT INTO salary (effective_from, monthly_salary) VALUES ('2026-05-01', 100000)");
        planSince("2026-10-01");
        phone = setAside("Phone", "4000");
        setAside("Festivals", "3000");
        for (YearMonth m = YearMonth.of(2026, 5); m.isBefore(NOV); m = m.plusMonths(1)) {
            commitments(m);
            spend(m.atDay(12), "Groceries", "6000");
            spend(m.atDay(14), EATING_OUT, "9000");
            spend(m.atDay(16), "Transport", "3000");
            spend(m.atDay(28), SHOPPING, "4500");
        }
    }

    private void planSince(String month) {
        jdbc.update("UPDATE user_profile SET commitments_set = ?, commitments_since = ?::date, savings_target_pct = 20 WHERE id = 1",
                month != null, month);
    }

    private Long setAside(String name, String amount) {
        Long id = jdbc.queryForObject("INSERT INTO set_aside (name, started_on) VALUES (?, '2026-10-01') RETURNING id", Long.class, name);
        jdbc.update("INSERT INTO set_aside_amount (set_aside_id, effective_from, monthly_amount) VALUES (?, '2026-10-01', ?::numeric)",
                id, amount);
        return id;
    }

    private void commitments(YearMonth m) {
        spend(m.atDay(1), "Rent", "12000");
        spend(m.atDay(1), "Home", "15000");
        spend(m.atDay(3), "Utilities", "2000");
        spend(m.atDay(5), "Bills", "3000");
        entry(m.atDay(5), "investment", "Investment", "20000", null);
    }

    private void spend(LocalDate day, String category, String amount) {
        entry(day, "expense", category, amount, null);
    }

    private void entry(LocalDate day, String type, String category, String amount, Long setAsideId) {
        jdbc.update("INSERT INTO transactions (txn_date, amount, txn_type, category, source, raw_ref, set_aside_id) "
                + "VALUES (?, ?::numeric, ?, ?, 'import', ?, ?)", day, amount, type, category, "test:" + REF.incrementAndGet(), setAsideId);
    }

    /** The wrap-up for October comes first in November: done, so that the week's card shows. */
    private void octoberIsDone() {
        jdbc.update("INSERT INTO check_in (kind, period_start) VALUES ('month', '2026-10-01')");
    }

    private static LocalDate nov(int day) {
        return NOV.atDay(day);
    }

    // ----------------------------------------------------------------- the week

    @Test
    void aNormalWeek() {
        octoberIsDone();
        commitments(NOV);
        spend(nov(4), "Groceries", "1000");
        spend(nov(9), "Groceries", "1500");
        spend(nov(12), EATING_OUT, "4000");
        spend(nov(15), "Transport", "800");
        spend(nov(16), "Transport", "300");              // Monday itself: the next week's

        CheckInService.Card card = on(MON_16_NOV).checkIns().card();
        CheckInService.Week week = card.week();

        assertThat(card.wrapUp()).isNull();
        assertThat(week.start()).isEqualTo(MON_9_NOV);
        assertThat(week.end()).isEqualTo(nov(15));
        assertThat(week.lastEntry()).isEqualTo(MON_16_NOV);
        assertThat(week.everythingIn()).isTrue();
        assertThat(week.spent()).isEqualByComparingTo("6300");
        assertThat(week.allowed()).isEqualByComparingTo("9566.67");   // 41,000 × 7/30
        assertThat(week.compared()).isTrue();
        assertThat(week.above()).isEqualTo(new Difference(EATING_OUT, money("4000"), money("2100"), money("1900")));
        assertThat(week.headingOver()).isEmpty();
        assertThat(week.perDay()).isEqualByComparingTo(on(MON_16_NOV).flexible().current().perDay());
        assertThat(week.over()).isNull();
        assertThat(card.backupDaysAgo()).isNull();       // no backup has ever run here
    }

    @Test
    void theWeeksSpending_isHowMuchHomesFigureRose() {
        octoberIsDone();
        commitments(NOV);
        spend(nov(7), "Bills", "400");                   // already above its commitment before the week
        spend(nov(8), EATING_OUT, "900");
        spend(nov(8), SHOPPING, "700");                  // the payment on the 13th doesn't reach back to it
        BigDecimal sundayBefore = on(nov(8)).flexible().current().everydaySpent();
        spend(nov(10), "Bills", "600");
        spend(nov(11), "Groceries", "1250");
        entry(nov(13), "expense", SHOPPING, "9000", phone);   // from the two months saved so far
        BigDecimal sunday = on(nov(15)).flexible().current().everydaySpent();

        CheckInService.Week week = on(MON_16_NOV).week();

        assertThat(week.spent()).isEqualByComparingTo(sunday.subtract(sundayBefore));
        assertThat(week.spent()).isEqualByComparingTo("2250");   // 1,250 + the 1,000 Phone couldn't cover
        assertThat(week.overCommitments()).containsExactly(new FlexibleMoneyService.Over("Bills", money("600")));   // not the 400 before
    }

    @Test
    void aCommitmentThatWentOver_isSaidOnce_andOnlyForTheWeekItHappened() {
        octoberIsDone();
        commitments(NOV);
        spend(nov(10), "Home", "2500");

        CheckInService.Week week = on(MON_16_NOV).week();
        assertThat(week.spent()).isEqualByComparingTo("0");
        assertThat(week.overCommitments()).containsExactly(new FlexibleMoneyService.Over("Home", money("2500")));
        assertThat(week.headingOver()).isEmpty();        // its own line has said it

        CheckInService.Week next = on(MON_16_NOV.plusWeeks(1)).week();
        assertThat(next.overCommitments()).isEmpty();
        assertThat(next.headingOver()).extracting(CheckInService.HeadingOver::category).containsExactly("Home");
    }

    @Test
    void aSetAsidePayment_isntEverydaySpending_andDoesntStandOut() {
        octoberIsDone();
        spend(nov(9), "Groceries", "1400");
        entry(nov(13), "expense", SHOPPING, "7500", phone);

        CheckInService.Week week = on(MON_16_NOV).week();

        assertThat(week.spent()).isEqualByComparingTo("1400");
        assertThat(week.above()).isNull();
        assertThat(week.compared()).isTrue();            // so it can say that nothing stood out
    }

    @Test
    void aWeekAcrossAMonthEnd_addsBothMonthsParts() {
        // Monday 26 October to Sunday 1 November: October's Shopping, and November's first rent.
        octoberIsDone();
        commitments(NOV);
        spend(LocalDate.of(2026, 10, 30), "Groceries", "700");
        spend(nov(1), "Groceries", "250");

        CheckInService.Week week = on(nov(2)).week();

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 10, 26));
        assertThat(week.spent()).isEqualByComparingTo("5450");         // 4,500 + 700 + 250; rent is a commitment
        assertThat(week.allowed()).isEqualByComparingTo("9302.15");    // 41,000 × 6/31 + 41,000 × 1/30
        assertThat(week.above().category()).isEqualTo(SHOPPING);
        assertThat(week.above().usual()).isEqualByComparingTo("1020.97");   // 4,500 × 6/31 + 4,500 × 1/30
    }

    @Test
    void aWeekPartlyBeforeThePlan_saysNothingAboutThePlan_andLeavesRentOut() {
        planSince("2026-11-01");
        jdbc.update("DELETE FROM category_budget WHERE category = 'Rent'");   // no commitment to take it out
        spend(nov(1), "Rent", "12000");
        spend(nov(1), "Bills", "3400");                  // above a budget that was no commitment in October
        spend(nov(1), "Groceries", "250");

        CheckInService.Week week = on(nov(2)).week();     // October had no plan: no wrap-up first

        assertThat(week.allowed()).isNull();
        assertThat(week.spent()).isEqualByComparingTo("4750");
        assertThat(week.overCommitments()).isEmpty();
    }

    @Test
    void rentWithoutACommitment_isEverydaySpending_butStillDoesntStandOut() {
        octoberIsDone();
        jdbc.update("DELETE FROM category_budget WHERE category = 'Rent'");
        spend(nov(9), "Rent", "12000");
        spend(nov(10), "Transport", "1300");

        CheckInService.Week week = on(MON_16_NOV).week();

        assertThat(week.spent()).isEqualByComparingTo("13300");         // as Home counts it
        assertThat(week.above().category()).isEqualTo("Transport");     // rent is paid on one day
    }

    @Test
    void whatStandsOut_isAtLeast500_andAQuarterAboveTheUsual() {
        octoberIsDone();
        spend(nov(10), "Transport", "1190");             // 490 above its usual 700
        assertThat(on(MON_16_NOV).week().above()).isNull();

        spend(nov(10), "Transport", "10");               // 500 above
        assertThat(on(MON_16_NOV).week().above().category()).isEqualTo("Transport");

        // 500 is far less than a quarter of 21,000.
        assertThat(Difference.of(EATING_OUT, money("21500"), money("21000")).standsOut()).isFalse();
        assertThat(Difference.of(EATING_OUT, money("26250"), money("21000")).standsOut()).isTrue();
    }

    @Test
    void budgetsHeadingOver_areNamed_theFurthestFirst() {
        octoberIsDone();
        spend(nov(3), "Rent", "12500");                  // 500 above its commitment, before the week
        spend(nov(3), "Transport", "2500");              // 16 days in: on pace for 4,687 of 4,000
        spend(nov(4), EATING_OUT, "9800");               // on pace for 18,375 of 10,000

        CheckInService.Week week = on(MON_16_NOV).week();

        assertThat(week.above()).isNull();
        assertThat(week.headingOver())
                .extracting(CheckInService.HeadingOver::category, h -> h.budget().intValue(), CheckInService.HeadingOver::commitment)
                .containsExactly(tuple(EATING_OUT, 10000, false), tuple("Transport", 4000, false), tuple("Rent", 12000, true));
        // Only Rent is over already; the other two are heading there.
        assertThat(week.headingOver()).extracting(h -> h.over() == null ? null : h.over().intValue()).containsExactly(null, null, 500);
    }

    @Test
    void overThePlan_saysHowFar_insteadOfAnAmountADay() {
        octoberIsDone();
        spend(nov(12), SHOPPING, "45000");

        CheckInService.Week week = on(MON_16_NOV).week();

        assertThat(week.perDay()).isNull();
        assertThat(week.over()).isEqualByComparingTo("4000");
    }

    @Test
    void entriesThatStopBeforeSunday_arentEverythingIn_untilNothingSince() {
        octoberIsDone();
        spend(nov(13), "Groceries", "900");
        assertThat(on(MON_16_NOV).week().everythingIn()).isFalse();
        assertThat(on(MON_16_NOV).week().lastEntry()).isEqualTo(nov(13));

        profiles.markCaughtUp(MON_16_NOV);
        assertThat(on(MON_16_NOV).week().everythingIn()).isTrue();
    }

    @Test
    void withoutEarlierMonths_nothingIsCompared_andWithoutAnyEntriesThereIsNoCard() {
        octoberIsDone();
        jdbc.update("DELETE FROM transactions");
        assertThat(on(MON_16_NOV).checkIns().card()).isEqualTo(new CheckInService.Card(null, null, null));

        spend(nov(12), "Groceries", "5000");
        CheckInService.Week week = on(MON_16_NOV).week();
        assertThat(week.compared()).isFalse();
        assertThat(week.above()).isNull();
        assertThat(week.spent()).isEqualByComparingTo("5000");
    }

    // ----------------------------------------------------------------- which card

    @Test
    void theWrapUpComesFirst_thenTheWeek_andEachStaysAwayOnceDone() {
        App app = on(MON_16_NOV);
        assertThat(app.checkIns().card().wrapUp().month()).isEqualTo(YearMonth.of(2026, 10));
        assertThat(app.checkIns().card().week()).isNull();

        app.checkIns().done("month", LocalDate.of(2026, 10, 1));
        assertThat(app.checkIns().card().wrapUp()).isNull();
        assertThat(app.week().start()).isEqualTo(MON_9_NOV);

        app.checkIns().done("week", MON_9_NOV);
        app.checkIns().done("week", MON_9_NOV);          // twice is the same as once
        assertThat(app.checkIns().card()).isEqualTo(new CheckInService.Card(null, null, null));
        assertThat(on(nov(22)).checkIns().card().week()).isNull();        // still that week's Sunday

        assertThat(on(nov(23)).week().start()).isEqualTo(MON_16_NOV);     // Monday: the next one
        assertThat(on(DEC_1).checkIns().card().wrapUp().month()).isEqualTo(NOV);
    }

    @Test
    void aMonthWithoutAPlan_isntWrappedUpOnHome_soTheWeekShows() {
        planSince("2026-11-01");
        assertThat(on(MON_16_NOV).checkIns().card().wrapUp()).isNull();
        assertThat(on(MON_16_NOV).week()).isNotNull();
        assertThat(on(DEC_1).checkIns().card().wrapUp().month()).isEqualTo(NOV);

        planSince(null);
        assertThat(on(DEC_1).checkIns().card().wrapUp()).isNull();
        assertThat(on(DEC_1).week().perDay()).isNull();
    }

    @Test
    void doneIsRefused_forAPeriodThatIsntOver_orIsntOne() {
        CheckInService checkIns = on(MON_16_NOV).checkIns();

        assertThatThrownBy(() -> checkIns.done("week", MON_16_NOV)).isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> checkIns.done("month", nov(1))).isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> checkIns.done("week", nov(10))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> checkIns.done("month", nov(2))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> checkIns.done("year", nov(1))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> checkIns.done("week", null)).isInstanceOf(BadRequestException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM check_in", Integer.class)).isZero();
    }

    @Test
    void aBackupMoreThanThreeDaysOld_isSaidOnEitherCard() {
        jdbc.update("UPDATE user_profile SET last_backup_at = '2026-11-13 23:30+05:30'");
        assertThat(on(MON_16_NOV).checkIns().card().backupDaysAgo()).isNull();      // three days

        jdbc.update("UPDATE user_profile SET last_backup_at = '2026-11-12 23:30+05:30'");
        assertThat(on(MON_16_NOV).checkIns().card().wrapUp()).isNotNull();
        assertThat(on(MON_16_NOV).checkIns().card().backupDaysAgo()).isEqualTo(4);
        octoberIsDone();
        assertThat(on(MON_16_NOV).checkIns().card().week()).isNotNull();
        assertThat(on(MON_16_NOV).checkIns().card().backupDaysAgo()).isEqualTo(4);
    }

    // ----------------------------------------------------------------- the month

    @Test
    void aFinishedMonth_isWrappedUp() {
        commitments(NOV);
        spend(nov(8), "Groceries", "4400");              // 1,600 less than usual
        spend(nov(9), EATING_OUT, "9400");               // 400 more: not worth a line
        spend(nov(20), "Transport", "5300");             // 2,300 more
        spend(nov(21), "Health/Fitness", "900");         // never before
        entry(nov(25), "expense", SHOPPING, "7000", phone);

        WrapUpService.WrapUp w = on(DEC_1).wrapUps().of(NOV);

        assertThat(w.lastEntry()).isEqualTo(nov(25));
        assertThat(w.everythingIn()).isFalse();
        assertThat(w.notRecorded()).isEmpty();
        // Salary 1,00,000; spent 32,000 + 4,400 + 9,400 + 5,300 + 900 + 7,000 = 59,000.
        assertThat(w.kept()).isEqualTo(new WrapUpService.Kept(new BigDecimal("41.0"), new BigDecimal("20.0"),
                new BigDecimal("21.0"), new BigDecimal("20.00"), null));
        assertThat(w.flexibleLeft()).isEqualByComparingTo("21000");   // 41,000 − 20,000
        assertThat(w.different()).extracting(Difference::category, d -> d.amount().intValue())
                .containsExactly(tuple(SHOPPING, -4500), tuple("Transport", 2300), tuple("Groceries", -1600));
        assertThat(w.setAsides()).extracting(SetAsideService.MonthEnd::name, s -> s.added().intValue(),
                        s -> s.paid().intValue(), s -> s.balance().intValue())
                .containsExactly(tuple("Phone", 4000, 7000, 1000), tuple("Festivals", 3000, 0, 6000));
        assertThat(w.overBudget()).isEmpty();
    }

    @Test
    void theWrapUpsFigures_areHomesOnTheLastDay_andInsights() {
        commitments(NOV);
        spend(nov(6), "Bills", "350");
        spend(nov(18), SHOPPING, "39000");
        FlexibleMoneyService.FlexibleMonth home = on(nov(30)).flexible().current();
        SalaryMonthService.MonthView insights = on(DEC_1).salaryMonths().month(NOV);

        WrapUpService.WrapUp w = on(DEC_1).wrapUps().of(NOV);

        assertThat(w.flexibleLeft()).isEqualByComparingTo(home.flexibleLeft());
        assertThat(w.kept().pct()).isEqualByComparingTo(insights.keptPct());

        spend(nov(28), "Groceries", "5000");             // logged late: the wrap-up follows
        assertThat(on(DEC_1).wrapUps().of(NOV).flexibleLeft()).isEqualByComparingTo("-3350");
    }

    @Test
    void aCommitmentWithNothingRecorded_isNamed_onlyInAMonthWithAPlan() {
        spend(nov(1), "Rent", "12000");
        spend(nov(30), "Groceries", "500");
        WrapUpService.WrapUp w = on(DEC_1).wrapUps().of(NOV);
        assertThat(w.everythingIn()).isTrue();
        assertThat(w.notRecorded()).containsExactly("Bills", "Home", "Investment", "Utilities");
        assertThat(w.different()).extracting(Difference::category)      // not that Bills was 3,000 less
                .containsExactly(EATING_OUT, "Groceries", SHOPPING);

        planSince("2026-12-01");
        w = on(DEC_1).wrapUps().of(NOV);
        assertThat(w.notRecorded()).isEmpty();
        assertThat(w.flexibleLeft()).isNull();
        assertThat(w.kept()).isNotNull();
    }

    @Test
    void investingMoreThanWasLeft_andSpendingMoreThanTheSalary() {
        entry(nov(5), "investment", "Investment", "30500", null);
        spend(nov(9), SHOPPING, "75000");
        WrapUpService.Kept kept = on(DEC_1).wrapUps().of(NOV).kept();
        assertThat(kept.pct()).isEqualByComparingTo("25");
        assertThat(kept.investedPct()).isEqualByComparingTo("30.5");
        assertThat(kept.unspentPct()).isEqualByComparingTo("-5.5");
        assertThat(kept.overspent()).isNull();

        spend(nov(10), SHOPPING, "26000");
        assertThat(on(DEC_1).wrapUps().of(NOV).kept().overspent()).isEqualByComparingTo("1000");

        jdbc.update("DELETE FROM salary");
        WrapUpService.WrapUp w = on(DEC_1).wrapUps().of(NOV);
        assertThat(w.kept()).isNull();
        assertThat(w.flexibleLeft()).isNull();
    }

    @Test
    void aBudgetMissedThreeMonthsInARow_isNamed() {
        spend(nov(5), "Transport", "4300");
        spend(LocalDate.of(2026, 10, 20), "Transport", "1300");      // 4,300 in October too
        assertThat(on(DEC_1).wrapUps().of(NOV).overBudget()).isEmpty();

        spend(LocalDate.of(2026, 9, 20), "Transport", "1300");
        assertThat(on(DEC_1).wrapUps().of(NOV).overBudget()).containsExactly("Transport");
    }

    @Test
    void theFirstMonthEver_hasNothingToCompareWith_andTheCurrentOneIsntOver() {
        WrapUpService.WrapUp may = on(DEC_1).wrapUps().of(YearMonth.of(2026, 5));
        assertThat(may.compared()).isFalse();
        assertThat(may.different()).isEmpty();
        assertThat(may.setAsides()).isEmpty();
        assertThat(may.kept().pct()).isEqualByComparingTo("45.5");

        assertThatThrownBy(() -> on(DEC_1).wrapUps().of(YearMonth.of(2026, 12))).isInstanceOf(UnprocessableException.class);
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount).setScale(2);
    }
}
