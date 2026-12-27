package com.xpsb.eip.budget;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 10 budget settings against real Postgres, starting from the Flyway-seeded defaults
 * (every budget effective from 2025-03-01). "Today" is fixed at 2026-12-15, so a change takes
 * effect from 2026-12-01 — and November must keep reading the old value. Each test runs in a
 * rolled-back transaction.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class BudgetServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final Clock DEC_15 = Clock.fixed(
            LocalDate.of(2026, 12, 15).atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant(), ZoneId.of("Asia/Kolkata"));
    private static final LocalDate DEC_1 = LocalDate.of(2026, 12, 1);
    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    private static final LocalDate SEEDED_FROM = LocalDate.of(2025, 3, 1);

    @Autowired
    private CategoryBudgetRepository budgetRepo;
    @Autowired
    private TransactionRepository transactions;
    @Autowired
    private com.xpsb.eip.repository.UserProfileRepository profiles;
    @Autowired
    private DataSource dataSource;

    private BudgetService service;
    private SummaryService summary;

    @BeforeEach
    void setUp() {
        service = new BudgetService(budgetRepo, transactions, profiles, DEC_15);
        summary = new SummaryService(transactions, budgetRepo, DEC_15);
    }

    @Test
    void current_listsEveryCategory_withTheSeededDefaults() {
        BudgetService.Settings s = service.current();

        assertThat(s.month()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(s.items()).extracting(BudgetService.Setting::category).containsExactlyElementsOf(Categories.ALL);
        BudgetService.Setting eatOut = item(s, "Eat Out/Order");
        assertThat(eatOut.budget()).isEqualByComparingTo("10000");
        assertThat(eatOut.since()).isEqualTo(SEEDED_FROM);
        assertThat(eatOut.goalType()).isEqualTo(GoalType.CAP);
        assertThat(item(s, "Investment").goalType()).isEqualTo(GoalType.TARGET);
        assertThat(item(s, "Utilities").budget()).isNull();
        assertThat(item(s, "Utilities").since()).isNull();
    }

    @Test
    void current_carriesEachCategorysTypicalMonth() {
        // Invented history, Jun–Nov: Eat Out every month; Investment from September only.
        JdbcTemplate sql = new JdbcTemplate(dataSource);
        long[] eatOut = {6000, 6400, 5800, 9000, 6200, 6300};
        for (int i = 0; i < 6; i++) {
            String day = YearMonth.of(2026, 6 + i).atDay(10).toString();
            insert(sql, day, eatOut[i], "Eat Out/Order", "expense", "test:eat" + i);
            if (i >= 3) {
                insert(sql, day, 15000, "Investment", "investment", "test:inv" + i);
            }
        }
        insert(sql, "2026-12-02", 50000, "Eat Out/Order", "expense", "test:dec");   // current month: not history

        BudgetService.Settings s = service.current();

        assertThat(item(s, "Eat Out/Order").typical()).isEqualByComparingTo("6250");   // (6200 + 6300) / 2
        assertThat(item(s, "Investment").typical()).isEqualByComparingTo("7500");      // 0, 0, 0, 15k, 15k, 15k
        assertThat(item(s, "Groceries").typical()).isNull();                            // no spend in the window

        // Review fix: the server works out what "Fill with my typical" puts in each box —
        // the typical month rounded up to the next ₹500, for spending budgets only.
        assertThat(item(s, "Eat Out/Order").suggested()).isEqualByComparingTo("6500");
        assertThat(item(s, "Investment").suggested()).isNull();                         // a target: not filled
        assertThat(item(s, "Groceries").suggested()).isNull();                          // no typical month
    }

    @Test
    void theFixedCategoriesAreCommitments_andSavingThemMarksThemSet() {
        BudgetService.Settings before = service.current();
        assertThat(before.commitmentsSet()).isFalse();
        assertThat(before.items().stream().filter(BudgetService.Setting::commitment).map(BudgetService.Setting::category))
                .containsExactlyInAnyOrder("Rent", "Home", "Investment", "Utilities", "Bills");

        service.update(List.of(new BudgetService.Change("Groceries", new BigDecimal("6000"))));
        assertThat(service.current().commitmentsSet()).isFalse();          // an everyday save

        BudgetService.Settings after = service.update(List.of(new BudgetService.Change("Rent", new BigDecimal("12000"))), true);
        assertThat(after.commitmentsSet()).isTrue();
        assertThat(service.current().commitmentsSet()).isTrue();
    }

    @Test
    void theMonthTheCommitmentsWereFirstSaved_isKept() {
        // Phase 13.4: it can't be worked out later, and earlier months have nothing to compare with.
        JdbcTemplate sql = new JdbcTemplate(dataSource);
        service.update(List.of(new BudgetService.Change("Groceries", new BigDecimal("6000"))));
        assertThat(sql.queryForObject("SELECT commitments_since FROM user_profile", LocalDate.class)).isNull();

        service.update(List.of(new BudgetService.Change("Rent", new BigDecimal("12000"))), true);
        assertThat(sql.queryForObject("SELECT commitments_since FROM user_profile", LocalDate.class)).isEqualTo(DEC_1);

        sql.update("UPDATE user_profile SET commitments_since = DATE '2026-10-01'");
        service.update(List.of(new BudgetService.Change("Rent", new BigDecimal("12500"))), true);
        assertThat(sql.queryForObject("SELECT commitments_since FROM user_profile", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 10, 1));
    }

    @Test
    void savingTheCommitments_leavesTheProfileVersionAlone_soAnOpenProfileFormStillSaves() {
        // Review fix: Plan's profile form reads the version once, when the tab opens. Saving the
        // commitments on the same tab must not make that version stale (409 on the next save).
        com.xpsb.eip.profile.ProfileService profileService = new com.xpsb.eip.profile.ProfileService(profiles);
        com.xpsb.eip.domain.UserProfile opened = profileService.get();
        Long version = opened.getVersion();
        BigDecimal target = opened.getSavingsTargetPct();

        service.update(List.of(new BudgetService.Change("Rent", new BigDecimal("12000"))), true);

        com.xpsb.eip.domain.UserProfile saved = profileService.update(
                new com.xpsb.eip.web.dto.ProfileUpdateRequest(1990, target, null, null, version));
        assertThat(saved.getBirthYear()).isEqualTo(1990);
        assertThat(service.current().commitmentsSet()).isTrue();
    }

    private static void insert(JdbcTemplate sql, String day, long amount, String category, String type, String ref) {
        sql.update("INSERT INTO transactions (txn_date, amount, category, txn_type, source, raw_ref) "
                + "VALUES (CAST(? AS date), ?, ?, ?, 'import', ?)", day, amount, category, type, ref);
    }

    @Test
    void change_appliesFromThisMonth_andLeavesPastMonthsAlone() {
        service.update(List.of(new BudgetService.Change("Eat Out/Order", new BigDecimal("12000"))));

        assertThat(activeOn(DEC_1).get("Eat Out/Order")).isEqualByComparingTo("12000");
        assertThat(activeOn(NOV_1).get("Eat Out/Order")).isEqualByComparingTo("10000");
        assertThat(item(service.current(), "Eat Out/Order").since()).isEqualTo(DEC_1);
        // The readers that matter: budget-vs-actual for each month.
        assertThat(bva(YearMonth.of(2026, 11), "Eat Out/Order")).isEqualByComparingTo("10000");
        assertThat(bva(YearMonth.of(2026, 12), "Eat Out/Order")).isEqualByComparingTo("12000");
        // The seeded row is closed the day before, not rewritten.
        CategoryBudget seeded = budgetRepo.findById(new CategoryBudget.Key("Eat Out/Order", SEEDED_FROM)).orElseThrow();
        assertThat(seeded.getMonthlyBudget()).isEqualByComparingTo("10000");
        assertThat(seeded.getEffectiveTo()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void reEditInTheSameMonth_replacesThatMonthsRow() {
        service.update(List.of(new BudgetService.Change("Eat Out/Order", new BigDecimal("12000"))));
        service.update(List.of(new BudgetService.Change("Eat Out/Order", new BigDecimal("9000"))));

        assertThat(rowsFor("Eat Out/Order")).hasSize(2);   // seeded (closed) + December
        assertThat(activeOn(DEC_1).get("Eat Out/Order")).isEqualByComparingTo("9000");
        assertThat(activeOn(NOV_1).get("Eat Out/Order")).isEqualByComparingTo("10000");
    }

    @Test
    void clearing_removesTheBudgetFromThisMonthOn() {
        service.update(List.of(new BudgetService.Change("Bills", null)));

        assertThat(activeOn(DEC_1)).doesNotContainKey("Bills");
        assertThat(activeOn(NOV_1).get("Bills")).isEqualByComparingTo("5000");
        assertThat(summary.budgetVsActual(YearMonth.of(2026, 12)))
                .extracting(BudgetVsActualItem::category).doesNotContain("Bills");
    }

    @Test
    void clearing_aBudgetSetThisMonth_deletesThatRow() {
        service.update(List.of(new BudgetService.Change("Utilities", new BigDecimal("2000"))));
        service.update(List.of(new BudgetService.Change("Utilities", null)));

        assertThat(rowsFor("Utilities")).isEmpty();
    }

    @Test
    void anUnbudgetedCategory_canGainABudget() {
        BudgetService.Settings s = service.update(
                List.of(new BudgetService.Change("Utilities", new BigDecimal("2500.50"))));

        assertThat(item(s, "Utilities").budget()).isEqualByComparingTo("2500.50");
        assertThat(item(s, "Utilities").since()).isEqualTo(DEC_1);
        assertThat(activeOn(NOV_1)).doesNotContainKey("Utilities");
    }

    @Test
    void anUnchangedValue_isANoOp_andKeepsItsSince() {
        service.update(List.of(new BudgetService.Change("Groceries", new BigDecimal("6000.00"))));

        assertThat(rowsFor("Groceries")).hasSize(1);
        assertThat(item(service.current(), "Groceries").since()).isEqualTo(SEEDED_FROM);
    }

    @Test
    void rowsScheduledLater_areReplaced() {
        budgetRepo.saveAndFlush(new CategoryBudget("Groceries", LocalDate.of(2027, 2, 1), new BigDecimal("7000")));

        service.update(List.of(new BudgetService.Change("Groceries", new BigDecimal("6500"))));

        assertThat(rowsFor("Groceries")).extracting(CategoryBudget::getEffectiveFrom)
                .containsExactlyInAnyOrder(SEEDED_FROM, DEC_1);
        assertThat(activeOn(LocalDate.of(2027, 3, 1)).get("Groceries")).isEqualByComparingTo("6500");
    }

    @Test
    void oneBadItem_rejectsTheWholeRequest() {
        assertThatThrownBy(() -> service.update(List.of(
                new BudgetService.Change("Eat Out/Order", new BigDecimal("15000")),
                new BudgetService.Change("Coffee", new BigDecimal("100")))))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("Coffee");

        assertThat(activeOn(DEC_1).get("Eat Out/Order")).isEqualByComparingTo("10000");
    }

    @Test
    void invalidAmountsAndShapes_areRejected() {
        assertThatThrownBy(() -> service.update(List.of(new BudgetService.Change("Bills", BigDecimal.ZERO))))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("more than zero");
        assertThatThrownBy(() -> service.update(List.of(new BudgetService.Change("Bills", new BigDecimal("-5")))))
                .isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.update(List.of(new BudgetService.Change("Bills", new BigDecimal("10.555")))))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("decimal");
        assertThatThrownBy(() -> service.update(List.of(new BudgetService.Change("Bills", new BigDecimal("1e11")))))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("too large");
        assertThatThrownBy(() -> service.update(List.of(
                new BudgetService.Change("Bills", new BigDecimal("10")),
                new BudgetService.Change("Bills", new BigDecimal("20")))))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("twice");
        assertThatThrownBy(() -> service.update(List.of()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(null))
                .isInstanceOf(BadRequestException.class);
    }

    private static BudgetService.Setting item(BudgetService.Settings s, String category) {
        return s.items().stream().filter(i -> i.category().equals(category)).findFirst().orElseThrow();
    }

    private Map<String, BigDecimal> activeOn(LocalDate date) {
        return budgetRepo.activeOn(date).stream()
                .collect(Collectors.toMap(CategoryBudget::getCategory, CategoryBudget::getMonthlyBudget));
    }

    private List<CategoryBudget> rowsFor(String category) {
        return budgetRepo.findAll().stream().filter(b -> b.getCategory().equals(category)).toList();
    }

    private BigDecimal bva(YearMonth month, String category) {
        Optional<BudgetVsActualItem> row = summary.budgetVsActual(month).stream()
                .filter(i -> i.category().equals(category)).findFirst();
        return row.orElseThrow().budget();
    }
}
