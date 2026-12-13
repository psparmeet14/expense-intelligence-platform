package com.xpsb.eip.categorization;

import java.util.List;
import java.util.Set;

/**
 * The closed set of 11 top-level categories the model must choose from
 * (phase-2 taxonomy). A prediction outside this set is recorded as
 * {@link #INVALID} — never silently coerced.
 */
public final class Categories {

    /** Ordered for stable report columns; also the exact strings injected into the prompt. */
    public static final List<String> ALL = List.of(
            "Bills", "Eat Out/Order", "Groceries", "Health/Fitness", "Home",
            "Investment", "Miscellaneous", "Rent", "Shopping & Salon", "Transport", "Utilities");

    public static final Set<String> SET = Set.copyOf(ALL);

    /**
     * Fixed costs: paid once a month at a known amount (Home — household support — lands as one
     * payment like Rent). Projections count them as recorded, never extrapolated, and since they
     * can be entered ahead they don't show how current the data is (Phase 13.1 freshness).
     */
    public static final Set<String> FIXED = Set.of("Rent", "Home", "Investment", "Utilities", "Bills");

    /** The one category recorded as the investment flow rather than spending. */
    public static final String INVESTMENT = "Investment";

    /** Sentinel for a model prediction that isn't one of the 11 categories. */
    public static final String INVALID = "INVALID";

    private Categories() {
    }

    public static boolean isValid(String category) {
        return category != null && SET.contains(category);
    }
}
