package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * The single user-asserted profile row (V5, Phase 7) — the facts the advisor needs
 * that no transaction carries: income, age, savings target, liquid savings. Singleton
 * ({@code id} is always 1, enforced by a DB CHECK). Optimistic-locked like the review
 * flow: the profile PATCH sends the {@code version} it read, so a stale edit gets 409.
 * {@code monthlyIncome} may be null — the advisor then reports PROFILE_INCOMPLETE rather
 * than inventing an income.
 */
@Entity
@Table(name = "user_profile")
public class UserProfile {

    @Id
    private Integer id;

    @Column(name = "monthly_income")
    private BigDecimal monthlyIncome;

    @Column(name = "birth_year")
    private Integer birthYear;

    @Column(name = "savings_target_pct", nullable = false)
    private BigDecimal savingsTargetPct;

    @Column(name = "liquid_savings")
    private BigDecimal liquidSavings;

    @Column(name = "liquid_savings_as_of")
    private LocalDate liquidSavingsAsOf;

    @Column(nullable = false)
    private String currency;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected UserProfile() { /* JPA */ }

    public Integer getId() { return id; }
    public BigDecimal getMonthlyIncome() { return monthlyIncome; }
    public Integer getBirthYear() { return birthYear; }
    public BigDecimal getSavingsTargetPct() { return savingsTargetPct; }
    public BigDecimal getLiquidSavings() { return liquidSavings; }
    public LocalDate getLiquidSavingsAsOf() { return liquidSavingsAsOf; }
    public String getCurrency() { return currency; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }

    // Mutable through the profile PATCH only.
    public void setMonthlyIncome(BigDecimal monthlyIncome) { this.monthlyIncome = monthlyIncome; }
    public void setBirthYear(Integer birthYear) { this.birthYear = birthYear; }
    public void setSavingsTargetPct(BigDecimal savingsTargetPct) { this.savingsTargetPct = savingsTargetPct; }
    public void setLiquidSavings(BigDecimal liquidSavings) { this.liquidSavings = liquidSavings; }
    public void setLiquidSavingsAsOf(LocalDate liquidSavingsAsOf) { this.liquidSavingsAsOf = liquidSavingsAsOf; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
