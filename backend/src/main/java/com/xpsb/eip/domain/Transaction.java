package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Mapping of the {@code transactions} table (schema owned by Flyway). Historically a
 * read-only host for the aggregate queries; the Task 3 review write path added the one
 * mutable slice — the categorization fields ({@code merchant}, {@code subcategory},
 * {@code categorization_*}) plus {@code @Version} optimistic locking. Everything else
 * (amount, date, txn_type, category, raw_ref) stays immutable through the app: the
 * review flow exposes setters only for the categorization slice, never the trusted row.
 */
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @Column(name = "txn_id")
    private UUID txnId;

    @Column(name = "txn_date", nullable = false)
    private LocalDate txnDate;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Column(name = "txn_type", nullable = false)
    private String txnType;

    @Column(nullable = false)
    private String category;

    private String subcategory;

    private String merchant;

    private String description;

    @Column(nullable = false)
    private String source;

    @Column(name = "categorization_source")
    private String categorizationSource;

    @Column(name = "categorization_confidence")
    private BigDecimal categorizationConfidence;

    @Column(name = "categorization_status")
    private String categorizationStatus;

    /**
     * Line-item split state (V4, Phase 5). The ONLY parent column the split flow may
     * write — items live in {@code transaction_items}; amount/category/raw_ref stay
     * immutable, so reconciliation is untouched by construction.
     */
    @Column(name = "split_status")
    private String splitStatus;

    /**
     * Paid from this set-aside (V7, Phase 13.3); null = from the month's own money. Written only by
     * {@code TransactionRepository.assignSetAside}, so a review or split save of a copy loaded
     * before a move can't write the old value back.
     */
    @Column(name = "set_aside_id", insertable = false, updatable = false)
    private Long setAsideId;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    /** Optimistic lock (V3). Stale review edits get 409, never a silent clobber. */
    @Version
    @Column(nullable = false)
    private Long version;

    protected Transaction() { /* JPA */ }

    public UUID getTxnId() { return txnId; }
    public LocalDate getTxnDate() { return txnDate; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getTxnType() { return txnType; }
    public String getCategory() { return category; }
    public String getSubcategory() { return subcategory; }
    public String getMerchant() { return merchant; }
    public String getDescription() { return description; }
    public String getSource() { return source; }
    public String getCategorizationSource() { return categorizationSource; }
    public BigDecimal getCategorizationConfidence() { return categorizationConfidence; }
    public String getCategorizationStatus() { return categorizationStatus; }
    public String getSplitStatus() { return splitStatus; }
    public Long getVersion() { return version; }
    public Long getSetAsideId() { return setAsideId; }

    // Review/split-mutable slice only — no setters exist for the trusted row fields.
    public void setSplitStatus(String splitStatus) { this.splitStatus = splitStatus; }
    public void setSubcategory(String subcategory) { this.subcategory = subcategory; }
    public void setMerchant(String merchant) { this.merchant = merchant; }
    public void setCategorizationSource(String categorizationSource) { this.categorizationSource = categorizationSource; }
    public void setCategorizationConfidence(BigDecimal categorizationConfidence) { this.categorizationConfidence = categorizationConfidence; }
    public void setCategorizationStatus(String categorizationStatus) { this.categorizationStatus = categorizationStatus; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
