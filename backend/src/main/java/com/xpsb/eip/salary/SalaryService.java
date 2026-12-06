package com.xpsb.eip.salary;

import com.xpsb.eip.domain.Salary;
import com.xpsb.eip.repository.SalaryRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * The monthly salary (Phase 12) — the one home of the income figure, read by the Overview's
 * month card and by the Advisor. Date-versioned like budgets: a change applies from the CURRENT
 * month onward, so past months keep the salary they had (a raise never rewrites what earlier
 * months saved). "All months" replaces the history with one value — for first-time setup or a
 * correction; the very first salary ever set behaves that way too, since there is no history.
 */
@Service
public class SalaryService {

    /** DECIMAL(12,2): ten integer digits. */
    private static final BigDecimal MAX_SALARY = new BigDecimal("9999999999.99");

    private final SalaryRepository salaries;
    private final TransactionRepository transactions;
    private final Clock clock;

    @Autowired
    public SalaryService(SalaryRepository salaries, TransactionRepository transactions) {
        this(salaries, transactions, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public SalaryService(SalaryRepository salaries, TransactionRepository transactions, Clock clock) {
        this.salaries = salaries;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** The salary in effect in {@code month}; {@code salary}/{@code since} null when none is set. */
    public record Setting(YearMonth month, BigDecimal salary, LocalDate since) {}

    @Transactional(readOnly = true)
    public Setting current() {
        YearMonth month = YearMonth.now(clock);
        Optional<Salary> s = salaries.activeOn(month.atDay(1));
        return new Setting(month, s.map(Salary::getMonthlySalary).orElse(null),
                s.map(Salary::getEffectiveFrom).orElse(null));
    }

    /** The salary that applied in {@code month}, or null when none was set. */
    @Transactional(readOnly = true)
    public BigDecimal salaryFor(YearMonth month) {
        return salaries.activeOn(month.atDay(1)).map(Salary::getMonthlySalary).orElse(null);
    }

    @Transactional
    public Setting set(BigDecimal salary, boolean allMonths) {
        validate(salary);
        BigDecimal amount = salary.setScale(2, RoundingMode.UNNECESSARY);
        LocalDate from = YearMonth.now(clock).atDay(1);

        if (allMonths || salaries.count() == 0) {
            salaries.deleteAll();
            salaries.flush();
            salaries.save(new Salary(historyStart(from), amount));
        } else {
            Optional<Salary> active = salaries.activeOn(from);
            if (active.isPresent() && active.get().getMonthlySalary().compareTo(amount) == 0) {
                return current();   // unchanged — keep the row and its "since"
            }
            salaries.deleteAll(salaries.startingAfter(from));
            if (active.isPresent() && active.get().getEffectiveFrom().equals(from)) {
                active.get().setMonthlySalary(amount);
            } else {
                active.ifPresent(a -> a.endOn(from.minusDays(1)));
                salaries.save(new Salary(from, amount));
            }
        }
        salaries.flush();
        return current();
    }

    /** First day of the earliest recorded month — "all months" means all the data there is. */
    private LocalDate historyStart(LocalDate currentMonthStart) {
        List<String> months = transactions.months();
        if (months.isEmpty()) {
            return currentMonthStart;
        }
        LocalDate first = YearMonth.parse(months.get(0)).atDay(1);
        return first.isBefore(currentMonthStart) ? first : currentMonthStart;
    }

    private static void validate(BigDecimal salary) {
        if (salary == null || salary.signum() <= 0) {
            throw new UnprocessableException("salary must be more than zero");
        }
        if (salary.stripTrailingZeros().scale() > 2) {
            throw new UnprocessableException("salary: at most 2 decimal places");
        }
        if (salary.compareTo(MAX_SALARY) > 0) {
            throw new UnprocessableException("salary is too large");
        }
    }
}
