package com.xpsb.eip.salary;

import com.xpsb.eip.domain.Salary;
import com.xpsb.eip.repository.SalaryRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.UnprocessableException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 12 salary versioning against real Postgres. "Today" is 2026-12-06 and the recorded
 * history starts in March 2025 (one fixture transaction), so "all months" means from 2025-03-01
 * and a change applies from 2026-12-01. Each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class SalaryServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Clock DEC_6 = Clock.fixed(LocalDate.of(2026, 12, 6).atStartOfDay(IST).toInstant(), IST);
    private static final YearMonth DEC = YearMonth.of(2026, 12);
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    private static final YearMonth MAR_2025 = YearMonth.of(2025, 3);

    @Autowired
    private SalaryRepository salaries;
    @Autowired
    private TransactionRepository transactions;
    @Autowired
    private DataSource dataSource;

    private SalaryService service;

    @BeforeEach
    void setUp() {
        new JdbcTemplate(dataSource).update("INSERT INTO transactions (txn_date, amount, category, source, raw_ref) "
                + "VALUES ('2025-03-14', 100, 'Groceries', 'import', 'test:first')");
        service = new SalaryService(salaries, transactions, DEC_6);
    }

    @Test
    void noSalary_readsAsNull() {
        assertThat(service.current().salary()).isNull();
        assertThat(service.current().since()).isNull();
        assertThat(service.salaryFor(NOV)).isNull();
    }

    @Test
    void theFirstSalaryEverSet_coversEveryRecordedMonth() {
        SalaryService.Setting s = service.set(new BigDecimal("110000"), false);

        assertThat(s.month()).isEqualTo(DEC);
        assertThat(s.salary()).isEqualByComparingTo("110000");
        assertThat(s.since()).isEqualTo(MAR_2025.atDay(1));
        assertThat(service.salaryFor(MAR_2025)).isEqualByComparingTo("110000");
    }

    @Test
    void aChange_appliesFromThisMonth_andPastMonthsKeepTheirSalary() {
        service.set(new BigDecimal("100000"), false);
        service.set(new BigDecimal("110000"), false);

        assertThat(service.salaryFor(NOV)).isEqualByComparingTo("100000");
        assertThat(service.salaryFor(DEC)).isEqualByComparingTo("110000");
        assertThat(service.current().since()).isEqualTo(DEC.atDay(1));
        Salary old = salaries.findById(MAR_2025.atDay(1)).orElseThrow();
        assertThat(old.getEffectiveTo()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void reEditingInTheSameMonth_replacesThatMonthsValue() {
        service.set(new BigDecimal("100000"), false);
        service.set(new BigDecimal("110000"), false);
        service.set(new BigDecimal("128500.50"), false);

        assertThat(salaries.count()).isEqualTo(2);
        assertThat(service.salaryFor(DEC)).isEqualByComparingTo("128500.50");
        assertThat(service.salaryFor(NOV)).isEqualByComparingTo("100000");
    }

    @Test
    void anUnchangedValue_isANoOp_andKeepsItsSince() {
        service.set(new BigDecimal("100000"), false);
        service.set(new BigDecimal("100000.00"), false);

        assertThat(salaries.count()).isEqualTo(1);
        assertThat(service.current().since()).isEqualTo(MAR_2025.atDay(1));
    }

    @Test
    void allMonths_replacesTheWholeHistory() {
        service.set(new BigDecimal("100000"), false);
        service.set(new BigDecimal("110000"), false);

        service.set(new BigDecimal("125000"), true);

        assertThat(salaries.count()).isEqualTo(1);
        assertThat(service.salaryFor(MAR_2025)).isEqualByComparingTo("125000");
        assertThat(service.salaryFor(NOV)).isEqualByComparingTo("125000");
        assertThat(service.salaryFor(DEC)).isEqualByComparingTo("125000");
    }

    @Test
    void invalidSalaries_areRejected() {
        assertThatThrownBy(() -> service.set(null, false)).isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.set(BigDecimal.ZERO, false)).isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.set(new BigDecimal("-1"), false)).isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.set(new BigDecimal("1000.555"), false))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("decimal");
        assertThatThrownBy(() -> service.set(new BigDecimal("1e11"), false))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("too large");
        assertThat(salaries.count()).isZero();
    }
}
