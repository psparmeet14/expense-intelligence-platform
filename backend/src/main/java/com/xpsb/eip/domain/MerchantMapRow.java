package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Read-only mapping of a {@code merchant_map} rule row (the rule layer).
 * {@code merchant} (V3) is the canonical name a human-confirmed rule carries;
 * curated-file rules are match-only and leave it null.
 */
@Entity
@Table(name = "merchant_map")
public class MerchantMapRow {

    @Id
    @Column(name = "merchant_pattern")
    private String merchantPattern;

    private String merchant;
    private String category;
    private String subcategory;

    protected MerchantMapRow() { /* JPA */ }

    public String getMerchantPattern() { return merchantPattern; }
    public String getMerchant() { return merchant; }
    public String getCategory() { return category; }
    public String getSubcategory() { return subcategory; }
}
