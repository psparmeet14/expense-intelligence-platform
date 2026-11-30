package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** Read-only mapping of {@code category_budget} (PK = category + effective_from). */
@Entity
@Table(name = "category_budget")
public class CategoryBudget {

    @Embeddable
    public static class Key implements Serializable {
        @Column(nullable = false)
        private String category;

        @Column(name = "effective_from", nullable = false)
        private LocalDate effectiveFrom;

        protected Key() { /* JPA */ }

        public Key(String category, LocalDate effectiveFrom) {
            this.category = category;
            this.effectiveFrom = effectiveFrom;
        }

        public String getCategory() { return category; }
        public LocalDate getEffectiveFrom() { return effectiveFrom; }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k
                    && Objects.equals(category, k.category)
                    && Objects.equals(effectiveFrom, k.effectiveFrom);
        }

        @Override
        public int hashCode() { return Objects.hash(category, effectiveFrom); }
    }

    @EmbeddedId
    private Key id;

    @Column(name = "monthly_budget", nullable = false)
    private BigDecimal monthlyBudget;

    @Column(nullable = false)
    private String currency;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    protected CategoryBudget() { /* JPA */ }

    public CategoryBudget(String category, LocalDate effectiveFrom, BigDecimal monthlyBudget) {
        this.id = new Key(category, effectiveFrom);
        this.monthlyBudget = monthlyBudget;
        this.currency = "INR";
    }

    public String getCategory() { return id.getCategory(); }
    public LocalDate getEffectiveFrom() { return id.getEffectiveFrom(); }
    public BigDecimal getMonthlyBudget() { return monthlyBudget; }
    public String getCurrency() { return currency; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
}
