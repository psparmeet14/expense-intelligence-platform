package com.xpsb.eip.repository;

import com.xpsb.eip.domain.CategoryBudget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface CategoryBudgetRepository extends JpaRepository<CategoryBudget, CategoryBudget.Key> {

    /** Budgets in effect on the given date (effective_to NULL = still active). */
    @Query("""
            SELECT b FROM CategoryBudget b
            WHERE b.id.effectiveFrom <= :onDate
              AND (b.effectiveTo IS NULL OR b.effectiveTo >= :onDate)
            """)
    List<CategoryBudget> activeOn(@Param("onDate") LocalDate onDate);

    /** A category's rows that only start after {@code date} (Phase 10 replaces them). */
    @Query("""
            SELECT b FROM CategoryBudget b
            WHERE b.id.category = :category AND b.id.effectiveFrom > :date
            """)
    List<CategoryBudget> startingAfter(@Param("category") String category, @Param("date") LocalDate date);
}
