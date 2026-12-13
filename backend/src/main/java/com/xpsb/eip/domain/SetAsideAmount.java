package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Mapping of {@code set_aside_amount} (V7, Phase 13.3): a set-aside's monthly amount, versioned
 * by date like {@link CategoryBudget} — a row applies from {@code effective_from} through
 * {@code effective_to} (NULL = still active).
 */
@Entity
@Table(name = "set_aside_amount")
public class SetAsideAmount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "set_aside_id", nullable = false)
    private Long setAsideId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "monthly_amount", nullable = false)
    private BigDecimal monthlyAmount;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    protected SetAsideAmount() { /* JPA */ }

    public SetAsideAmount(Long setAsideId, LocalDate effectiveFrom, BigDecimal monthlyAmount) {
        this.setAsideId = setAsideId;
        this.effectiveFrom = effectiveFrom;
        this.monthlyAmount = monthlyAmount;
    }

    public Long getId() { return id; }
    public Long getSetAsideId() { return setAsideId; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public BigDecimal getMonthlyAmount() { return monthlyAmount; }
    public LocalDate getEffectiveTo() { return effectiveTo; }

    /** Same-month re-edit: the row already starts at the month being set. */
    public void setMonthlyAmount(BigDecimal monthlyAmount) { this.monthlyAmount = monthlyAmount; }

    /** Close the row so it stops applying after {@code lastDay}. */
    public void endOn(LocalDate lastDay) { this.effectiveTo = lastDay; }
}
