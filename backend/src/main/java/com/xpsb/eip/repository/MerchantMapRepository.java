package com.xpsb.eip.repository;

import com.xpsb.eip.domain.MerchantMapRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MerchantMapRepository extends JpaRepository<MerchantMapRow, String> {

    /**
     * The best rule for a description within a category: match against each stored
     * pattern with SQL {@code LIKE} (an author can write an exact string or a
     * {@code %wildcard%}), preferring the most specific (longest) pattern for
     * determinism. Category-scoped so a token rule can't misfire across categories.
     */
    @Query(value = """
            SELECT * FROM merchant_map
            WHERE category = :category
              AND lower(:description) LIKE lower(merchant_pattern)
            ORDER BY length(merchant_pattern) DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<MerchantMapRow> findBestMatch(@Param("description") String description,
                                           @Param("category") String category);

    /** Same, but across all categories — the rule's category is the proposal (live suggest). */
    @Query(value = """
            SELECT * FROM merchant_map
            WHERE lower(:description) LIKE lower(merchant_pattern)
            ORDER BY length(merchant_pattern) DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<MerchantMapRow> findBestMatchAnyCategory(@Param("description") String description);

    /**
     * Learn a rule from a human CONFIRM (Task 3 §feedback): runtime-learned rules live in
     * the TABLE (they must survive deployment), unlike the pre-runtime curated .txt seeds.
     * Called inside the review transaction, so the rule commits atomically with the row.
     */
    @Modifying
    @Query(value = """
            INSERT INTO merchant_map (merchant_pattern, merchant, category, subcategory)
            VALUES (:pattern, :merchant, :category, :subcategory)
            ON CONFLICT (merchant_pattern)
            DO UPDATE SET merchant = EXCLUDED.merchant,
                          category = EXCLUDED.category,
                          subcategory = EXCLUDED.subcategory
            """, nativeQuery = true)
    void upsertLearnedRule(@Param("pattern") String pattern,
                           @Param("merchant") String merchant,
                           @Param("category") String category,
                           @Param("subcategory") String subcategory);
}
