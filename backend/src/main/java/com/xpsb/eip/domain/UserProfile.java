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
 * that no transaction carries: age, savings target, liquid savings. Singleton
 * ({@code id} is always 1, enforced by a DB CHECK). Optimistic-locked like the review
 * flow: the profile PATCH sends the {@code version} it read, so a stale edit gets 409.
 * Income moved to the date-versioned {@code salary} table in V6 (Phase 12) — see
 * {@link com.xpsb.eip.salary.SalaryService}.
 */
@Entity
@Table(name = "user_profile")
public class UserProfile {

    @Id
    private Integer id;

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

    /** Phase 13.3: true once the owner has saved Plan's monthly commitments (V7). */
    @Column(name = "commitments_set", nullable = false)
    private boolean commitmentsSet;

    /**
     * "Nothing since" (V8, Phase 13.4): the owner said everything up to this day is logged. Written
     * only by {@code UserProfileRepository.markCaughtUp}, so saving the profile form can't undo it.
     */
    @Column(name = "caught_up_to", insertable = false, updatable = false)
    private LocalDate caughtUpTo;

    /** The first month whose commitments the owner saved (V8); written only by {@code markCommitmentsSet}. */
    @Column(name = "commitments_since", insertable = false, updatable = false)
    private LocalDate commitmentsSince;

    /** The last good automatic backup (V8), written only by {@code db/backup-daily.sh}; null where none runs. */
    @Column(name = "last_backup_at", insertable = false, updatable = false)
    private OffsetDateTime lastBackupAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected UserProfile() { /* JPA */ }

    public Integer getId() { return id; }
    public Integer getBirthYear() { return birthYear; }
    public BigDecimal getSavingsTargetPct() { return savingsTargetPct; }
    public BigDecimal getLiquidSavings() { return liquidSavings; }
    public LocalDate getLiquidSavingsAsOf() { return liquidSavingsAsOf; }
    public String getCurrency() { return currency; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
    public boolean isCommitmentsSet() { return commitmentsSet; }
    public LocalDate getCaughtUpTo() { return caughtUpTo; }
    public LocalDate getCommitmentsSince() { return commitmentsSince; }
    public OffsetDateTime getLastBackupAt() { return lastBackupAt; }

    // Mutable through the profile PATCH only.
    public void setBirthYear(Integer birthYear) { this.birthYear = birthYear; }
    public void setSavingsTargetPct(BigDecimal savingsTargetPct) { this.savingsTargetPct = savingsTargetPct; }
    public void setLiquidSavings(BigDecimal liquidSavings) { this.liquidSavings = liquidSavings; }
    public void setLiquidSavingsAsOf(LocalDate liquidSavingsAsOf) { this.liquidSavingsAsOf = liquidSavingsAsOf; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public void setCommitmentsSet(boolean commitmentsSet) { this.commitmentsSet = commitmentsSet; }
}
