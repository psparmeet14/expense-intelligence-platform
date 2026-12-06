package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Mapping of {@code salary} (V6, Phase 12): the monthly salary, versioned by date like
 * {@link CategoryBudget} — a row applies from {@code effective_from} through {@code effective_to}
 * (NULL = still active). Only {@link com.xpsb.eip.salary.SalaryService} writes it.
 */
@Entity
@Table(name = "salary")
public class Salary {

    @Id
    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Column(name = "monthly_salary", nullable = false)
    private BigDecimal monthlySalary;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    protected Salary() { /* JPA */ }

    public Salary(LocalDate effectiveFrom, BigDecimal monthlySalary) {
        this.effectiveFrom = effectiveFrom;
        this.monthlySalary = monthlySalary;
    }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public BigDecimal getMonthlySalary() { return monthlySalary; }
    public LocalDate getEffectiveTo() { return effectiveTo; }

    /** Same-month re-edit: the row already starts at the month being set. */
    public void setMonthlySalary(BigDecimal monthlySalary) { this.monthlySalary = monthlySalary; }

    /** Close the row so it stops applying after {@code lastDay}. */
    public void endOn(LocalDate lastDay) { this.effectiveTo = lastDay; }
}
