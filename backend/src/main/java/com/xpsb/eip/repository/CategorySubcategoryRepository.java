package com.xpsb.eip.repository;

import com.xpsb.eip.domain.CategorySubcategoryRow;
import org.springframework.data.jpa.repository.JpaRepository;

/** Loads the closed subcategory taxonomy. Small reference table — read whole and cached. */
public interface CategorySubcategoryRepository
        extends JpaRepository<CategorySubcategoryRow, CategorySubcategoryRow.Key> {
}
