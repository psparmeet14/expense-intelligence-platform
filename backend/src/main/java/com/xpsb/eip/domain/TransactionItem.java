package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One extracted line item of a multi-item transaction (V4, Phase 5) — "lunch (30)" out of
 * "lunch (30) + tea (30)". Child of {@code transactions} via {@code txn_id} (DB cascade on
 * parent delete). Items never carry financial truth: the parent amount is the source of
 * truth, and items only exist when they sum to it exactly (or as a PENDING_REVIEW proposal).
 */
@Entity
@Table(name = "transaction_items")
public class TransactionItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "txn_id", nullable = false)
    private UUID txnId;

    @Column(nullable = false)
    private String label;

    @Column(nullable = false)
    private BigDecimal amount;

    /** Optional; when present, a valid child of the PARENT's category (service-validated). */
    private String subcategory;

    /** LLM | HUMAN */
    @Column(nullable = false)
    private String source;

    /** AUTO_CONFIRMED | HUMAN_CONFIRMED | PENDING_REVIEW | REJECTED (categorization Status vocabulary). */
    @Column(nullable = false)
    private String status;

    protected TransactionItem() { /* JPA */ }

    public TransactionItem(UUID txnId, String label, BigDecimal amount, String subcategory,
                           String source, String status) {
        this.txnId = txnId;
        this.label = label;
        this.amount = amount;
        this.subcategory = subcategory;
        this.source = source;
        this.status = status;
    }

    public Long getItemId() { return itemId; }
    public UUID getTxnId() { return txnId; }
    public String getLabel() { return label; }
    public BigDecimal getAmount() { return amount; }
    public String getSubcategory() { return subcategory; }
    public String getSource() { return source; }
    public String getStatus() { return status; }

    public void setStatus(String status) { this.status = status; }
}
