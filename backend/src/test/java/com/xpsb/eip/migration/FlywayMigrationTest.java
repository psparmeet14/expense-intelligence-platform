package com.xpsb.eip.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Flyway migration tests (spec Task 2 §Testing) — the part the spec flags as the primary
 * risk. Drives Flyway directly against a Testcontainers Postgres, resetting the schema
 * before each test:
 *  - a fresh volume runs V1 → V2 → repeatable seeds and the schema is complete;
 *  - an existing (pre-Flyway) schema baselines at V1 and applies V2 non-destructively.
 */
@Testcontainers
class FlywayMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private Connection conn;

    @BeforeEach
    void freshSchema() throws Exception {
        conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        exec("DROP SCHEMA public CASCADE; CREATE SCHEMA public;");   // pristine per test
    }

    @AfterEach
    void closeConn() throws Exception {
        if (conn != null) {
            conn.close();
        }
    }

    private Flyway flyway() {
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load();
    }

    @Test
    void freshVolume_runsAllVersionedMigrationsAndRepeatableSeeds() throws Exception {
        flyway().migrate();

        // V2 columns + V3 (version, merchant_map.merchant) present; seeds applied
        assertThat(columnExists("transactions", "categorization_status")).isTrue();
        assertThat(columnExists("transactions", "version")).isTrue();
        assertThat(columnExists("merchant_map", "merchant")).isTrue();
        assertThat(count("category_subcategory")).isEqualTo(53);
        assertThat(count("category_budget")).isEqualTo(7);
        // all versioned migrations recorded, none as a baseline (schema was empty)
        assertThat(scalar("SELECT count(*) FROM flyway_schema_history WHERE version IN ('1','2','3')")).isEqualTo(3);
        assertThat(scalar("SELECT count(*) FROM flyway_schema_history WHERE type='BASELINE'")).isZero();
    }

    @Test
    void existingSchema_baselinesAtV1_thenAppliesLaterMigrations_nonDestructively() throws Exception {
        // Simulate the pre-Flyway dev DB: V1 schema present + real data, NO flyway history.
        exec(readClasspath("/db/migration/V1__baseline.sql"));
        exec("INSERT INTO transactions (txn_date, amount, category, source) "
                + "VALUES (DATE '2025-01-01', 100, 'Groceries', 'import')");
        assertThat(columnExists("transactions", "categorization_status")).isFalse();   // not there yet

        flyway().migrate();

        // baselined at V1 (V1 not re-run), V2+V3 applied on top, and the data row survived
        assertThat(scalar("SELECT count(*) FROM flyway_schema_history WHERE type='BASELINE'")).isEqualTo(1);
        assertThat(columnExists("transactions", "categorization_status")).isTrue();
        assertThat(columnExists("transactions", "version")).isTrue();
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("category_subcategory")).isEqualTo(53);   // repeatable seed still runs
    }

    // Phase 12: V6 moves the profile income into the date-versioned salary table — applied from
    // the first recorded month — then drops the column, so there's one home for the number.
    @Test
    void v6_carriesTheProfileIncomeIntoSalary_fromTheFirstRecordedMonth_andDropsTheColumn() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target("5")
                .load()
                .migrate();
        exec("INSERT INTO transactions (txn_date, amount, category, source) VALUES "
                + "('2025-03-14', 100, 'Groceries', 'import'), ('2026-11-02', 50, 'Groceries', 'import')");
        exec("UPDATE user_profile SET monthly_income = 100000 WHERE id = 1");

        flyway().migrate();

        assertThat(count("salary")).isEqualTo(1);
        assertThat(scalar("SELECT count(*) FROM salary WHERE effective_from = DATE '2025-03-01' "
                + "AND monthly_salary = 100000 AND effective_to IS NULL")).isEqualTo(1);
        assertThat(columnExists("user_profile", "monthly_income")).isFalse();
    }

    @Test
    void v6_withNoProfileIncome_leavesSalaryEmpty() throws Exception {
        flyway().migrate();

        assertThat(count("salary")).isZero();
        assertThat(columnExists("user_profile", "monthly_income")).isFalse();
    }

    // Phase 13.3: V7 adds set-asides. Existing entries stay unmarked, commitments start unset,
    // and an entry paid from a set-aside can't point at one that's gone.
    @Test
    void v7_addsSetAsides_andLeavesExistingDataAlone() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target("6")
                .load()
                .migrate();
        exec("INSERT INTO transactions (txn_date, amount, category, source) VALUES ('2026-11-02', 50, 'Groceries', 'import')");

        flyway().migrate();

        assertThat(scalar("SELECT count(*) FROM transactions WHERE set_aside_id IS NULL")).isEqualTo(1);
        assertThat(scalar("SELECT count(*) FROM user_profile WHERE id = 1 AND NOT commitments_set")).isEqualTo(1);
        exec("INSERT INTO set_aside (name, started_on) VALUES ('Phone', DATE '2026-11-01')");
        exec("INSERT INTO set_aside_amount (set_aside_id, effective_from, monthly_amount) "
                + "SELECT id, DATE '2026-11-01', 4000 FROM set_aside");
        exec("UPDATE transactions SET set_aside_id = (SELECT id FROM set_aside)");
        exec("DELETE FROM set_aside");
        assertThat(count("set_aside_amount")).isZero();
        assertThat(scalar("SELECT count(*) FROM transactions WHERE set_aside_id IS NULL")).isEqualTo(1);
        assertThatThrownBy(() -> exec("UPDATE transactions SET set_aside_id = 12345"))
                .isInstanceOf(java.sql.SQLException.class);
    }

    // Phase 13.4: V8 adds three dates to the profile. Commitments that were already saved get this
    // month, the earliest that's certain; everyone else starts empty.
    @Test
    void v8_addsTheProfileDates_andDatesCommitmentsAlreadySaved() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target("7")
                .load()
                .migrate();
        exec("UPDATE user_profile SET commitments_set = TRUE");

        flyway().migrate();

        assertThat(scalar("SELECT count(*) FROM user_profile WHERE commitments_since = date_trunc('month', current_date)::date "
                + "AND caught_up_to IS NULL AND last_backup_at IS NULL")).isEqualTo(1);
    }

    @Test
    void v8_withoutCommitments_leavesTheMonthEmpty() throws Exception {
        flyway().migrate();

        assertThat(scalar("SELECT count(*) FROM user_profile WHERE commitments_since IS NULL")).isEqualTo(1);
    }

    // Phase 13.4 part D: V10 adds which check-ins are done. A week starts on a Monday, a month on the 1st.
    @Test
    void v10_keepsOnlyRealWeeksAndMonths_eachOnce() throws Exception {
        flyway().migrate();

        exec("INSERT INTO check_in (kind, period_start) VALUES ('week', DATE '2026-12-14'), ('month', DATE '2026-12-01')");
        assertThat(scalar("SELECT count(*) FROM check_in WHERE done_at IS NOT NULL")).isEqualTo(2);
        for (String bad : new String[] {"('week', DATE '2026-12-15')", "('month', DATE '2026-12-02')",
                "('year', DATE '2026-01-01')", "('week', DATE '2026-12-14')"}) {
            assertThatThrownBy(() -> exec("INSERT INTO check_in (kind, period_start) VALUES " + bad))
                    .isInstanceOf(java.sql.SQLException.class);
        }
    }

    // --- helpers ---------------------------------------------------------------

    private void exec(String sql) throws Exception {
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
        }
    }

    private int scalar(String sql) throws Exception {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private int count(String table) throws Exception {
        return scalar("SELECT count(*) FROM " + table);
    }

    private boolean columnExists(String table, String column) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM information_schema.columns WHERE table_name = ? AND column_name = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String readClasspath(String path) throws Exception {
        try (InputStream in = FlywayMigrationTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("classpath resource not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
