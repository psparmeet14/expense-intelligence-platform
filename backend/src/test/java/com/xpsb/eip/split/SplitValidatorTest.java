package com.xpsb.eip.split;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static com.xpsb.eip.split.SplitValidator.Verdict;
import static org.assertj.core.api.Assertions.assertThat;

/** The sum gate, exhaustively (spec §Testing) — this IS the feature's correctness. */
class SplitValidatorTest {

    private static final Set<String> CHILDREN = Set.of("Restaurant", "Snacks/Beverages", "Cafe/Coffee");

    private static ExtractedItem item(String label, String amount, String sub) {
        return new ExtractedItem(label, new BigDecimal(amount), sub);
    }

    @Test
    void exactSum_valid() {
        var items = List.of(item("lunch", "30", "Restaurant"), item("tea", "30", "Snacks/Beverages"));
        assertThat(SplitValidator.validate(items, new BigDecimal("60.00"), CHILDREN)).isEqualTo(Verdict.VALID);
    }

    @Test
    void scaleInsensitive_30equals30point00() {
        var items = List.of(item("a", "30", null), item("b", "30.00", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.VALID);
    }

    @Test
    void offByOnePaisa_needsReview() {
        var items = List.of(item("lunch", "30.00", null), item("tea", "29.99", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("60.00"), CHILDREN)).isEqualTo(Verdict.NEEDS_REVIEW);
    }

    @Test
    void decimalItems_sumExactly() {
        var items = List.of(item("chicken", "412.50", null), item("nuggets", "187.25", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("599.75"), CHILDREN)).isEqualTo(Verdict.VALID);
        assertThat(SplitValidator.validate(items, new BigDecimal("868.02"), CHILDREN)).isEqualTo(Verdict.NEEDS_REVIEW);
    }

    @Test
    void singleItem_isNotASplit() {
        var items = List.of(item("lunch", "60", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.NOT_SPLITTABLE);
    }

    @Test
    void emptyOrNull_isNotSplittable() {
        assertThat(SplitValidator.validate(List.of(), new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.NOT_SPLITTABLE);
        assertThat(SplitValidator.validate(null, new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.NOT_SPLITTABLE);
    }

    @Test
    void duplicateLabels_areFine() {
        var items = List.of(item("tea", "10", null), item("tea", "15", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("25"), CHILDREN)).isEqualTo(Verdict.VALID);
    }

    @Test
    void zeroOrNegativeAmount_needsReview() {
        assertThat(SplitValidator.validate(
                List.of(item("a", "0", null), item("b", "60", null)), new BigDecimal("60"), CHILDREN))
                .isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(SplitValidator.validate(
                List.of(item("a", "-5", null), item("b", "65", null)), new BigDecimal("60"), CHILDREN))
                .isEqualTo(Verdict.NEEDS_REVIEW);
    }

    @Test
    void blankLabel_needsReview() {
        var items = List.of(item(" ", "30", null), item("tea", "30", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.NEEDS_REVIEW);
    }

    @Test
    void subcategoryOutsideParentTaxonomy_needsReview_evenWhenSumBalances() {
        var items = List.of(item("lunch", "30", "Fuel"), item("tea", "30", null));   // Fuel ∉ Eat Out children
        assertThat(SplitValidator.validate(items, new BigDecimal("60"), CHILDREN)).isEqualTo(Verdict.NEEDS_REVIEW);
    }

    @Test
    void nullSubcategory_isAllowed() {
        var items = List.of(item("lunch", "30", null), item("tea", "30", null));
        assertThat(SplitValidator.validate(items, new BigDecimal("60"), Set.of())).isEqualTo(Verdict.VALID);
    }
}
