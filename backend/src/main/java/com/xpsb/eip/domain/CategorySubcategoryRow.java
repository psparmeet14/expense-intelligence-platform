package com.xpsb.eip.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.util.Objects;

/**
 * Read-only mapping of the {@code category_subcategory} taxonomy seed (composite key).
 * Backs the {@code SubcategoryCatalog} — the valid children per top-level category.
 */
@Entity
@Table(name = "category_subcategory")
@IdClass(CategorySubcategoryRow.Key.class)
public class CategorySubcategoryRow {

    @Id
    private String category;

    @Id
    private String subcategory;

    protected CategorySubcategoryRow() { /* JPA */ }

    public String getCategory() { return category; }
    public String getSubcategory() { return subcategory; }

    /** Composite-key class for {@link IdClass}. */
    public static class Key implements Serializable {
        private String category;
        private String subcategory;

        public Key() { }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key key)) return false;
            return Objects.equals(category, key.category) && Objects.equals(subcategory, key.subcategory);
        }

        @Override
        public int hashCode() {
            return Objects.hash(category, subcategory);
        }
    }
}
