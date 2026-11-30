package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;

/**
 * Read-only mapping of {@code category_nature} (PK = category + subcategory). A row whose
 * subcategory is {@code ""} is the category default; a specific-subcategory row overrides
 * it. Reference data seeded by {@code R__seed_category_nature}.
 */
@Entity
@Table(name = "category_nature")
public class CategoryNature {

    /** Marker subcategory for the category-level default row. */
    public static final String DEFAULT = "";

    @Embeddable
    public static class Key implements Serializable {
        @Column(nullable = false)
        private String category;

        @Column(nullable = false)
        private String subcategory;

        protected Key() { /* JPA */ }

        public Key(String category, String subcategory) {
            this.category = category;
            this.subcategory = subcategory;
        }

        public String getCategory() { return category; }
        public String getSubcategory() { return subcategory; }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k
                    && Objects.equals(category, k.category)
                    && Objects.equals(subcategory, k.subcategory);
        }

        @Override
        public int hashCode() { return Objects.hash(category, subcategory); }
    }

    @EmbeddedId
    private Key id;

    @Column(nullable = false)
    private String nature;

    protected CategoryNature() { /* JPA */ }

    public String getCategory() { return id.getCategory(); }
    public String getSubcategory() { return id.getSubcategory(); }
    public String getNature() { return nature; }
}
