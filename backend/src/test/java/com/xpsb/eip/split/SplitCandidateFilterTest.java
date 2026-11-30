package com.xpsb.eip.split;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pre-filter corpus test (spec §Testing) — shapes lifted from the REAL description corpus
 * with amounts genericized. The filter's job: multi-item shapes in, single-amount and
 * joint-amount shapes out (a joint amount has no true itemization — sending it to the LLM
 * invites an invented split that would even balance).
 */
class SplitCandidateFilterTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "lunch (30) + tea (30)",                                        // the dominant shape
            "chicken roll (412.50) + nuggets (187.25)",                     // decimals
            "kirana (320) + protein bar,toothpaste (240) + fruits (150)",   // comma inside a label
            "music app (99) + phone care + (1049)",                         // '+' inside a label — parens anchor
            "auto (70) + cab (100) + bus (110) + intercity bus (206)",      // 4 items
            "bananas (25) + bread, milk (90) + eggs (60)",                  // joint label, own amount
            "60 (mall parking) + 40 (market parking)",                      // reversed: amount before (label)
            "tea (10 + 15)",                                                // sum inside parens = two teas
            "samosa stall (45 + 70)",
            "deposit (20k + 5k)",                                           // shorthand amounts, both sides digits
            "lunch (30), chocolate (20)",                                   // comma separator, 2 paren amounts
    })
    void multiItemShapes_areCandidates(String description) {
        assertThat(SplitCandidateFilter.isCandidate(description)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "lunch (60)",                        // single item
            "burger + coffee",                   // no amounts at all
            "Curd, Butter + Paneer",             // no amounts
            "milk + water (54)",                 // joint amount — no true itemization
            "shampoo + deo (490)",               // joint amount
            "ghee + milk (181)",                 // joint amount
            "lunch + chocolate (80)",            // joint amount
            "milk + water (54) + bread",         // joint amounts, trailing unpriced item
            "monthly rent",                      // no digits
            "recharge 399",                      // one bare amount, no split shape
    })
    void singleAndJointAmountShapes_areNot(String description) {
        assertThat(SplitCandidateFilter.isCandidate(description)).isFalse();
    }

    @Test
    void nullAndBlank_areNot() {
        assertThat(SplitCandidateFilter.isCandidate(null)).isFalse();
        assertThat(SplitCandidateFilter.isCandidate("   ")).isFalse();
    }
}
