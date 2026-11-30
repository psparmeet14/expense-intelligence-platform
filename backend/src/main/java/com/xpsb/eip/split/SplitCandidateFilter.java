package com.xpsb.eip.split;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic pre-filter (Phase 5 pipeline step 1): only descriptions shaped like
 * multi-item cells go to the LLM; everything else is {@code NOT_SPLITTABLE} for free.
 *
 * <p>A description is a candidate when either:
 * <ul>
 *   <li>it contains <b>two or more "(number)" groups</b> — the dominant real shape,
 *       "lunch (30) + tea (30)", "a (412.50) + b (187.25)", any separator; or</li>
 *   <li>it contains a <b>'+' with digits on both sides</b> — catches reversed shapes like
 *       "60 (mall parking) + 40 (market parking)" and in-paren sums "tea (10 + 15)".</li>
 * </ul>
 *
 * Deliberately NOT candidates (verified against the real corpus): "burger + coffee"
 * (no amounts at all) and joint-amount shapes like "milk + water (54)" or
 * "shampoo + deo (490)" — one amount covering several items has no true itemization,
 * and sending it to the LLM would invite an invented 27/27 split that would even pass
 * the sum gate. The '+'-with-digits-on-BOTH-sides rule excludes them by construction.
 */
public final class SplitCandidateFilter {

    /** "( 30 )", "(412.50)", "(1,049)" — an amount in parentheses. */
    private static final Pattern PAREN_AMOUNT = Pattern.compile("\\(\\s*\\d[\\d.,]*\\s*\\)");

    private SplitCandidateFilter() {
    }

    public static boolean isCandidate(String description) {
        if (description == null || description.isBlank()) {
            return false;
        }
        Matcher m = PAREN_AMOUNT.matcher(description);
        int parenAmounts = 0;
        while (m.find()) {
            if (++parenAmounts >= 2) {
                return true;
            }
        }
        return plusWithDigitsOnBothSides(description);
    }

    /** Any '+' whose left AND right fragments both contain a digit. */
    private static boolean plusWithDigitsOnBothSides(String description) {
        String[] parts = description.split("\\+");
        for (int i = 0; i + 1 < parts.length; i++) {
            if (containsDigit(parts[i]) && containsDigit(parts[i + 1])) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isDigit(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
