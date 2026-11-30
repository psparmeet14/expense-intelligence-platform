package com.xpsb.eip.split;

import com.xpsb.eip.review.ReviewAction;

import java.util.List;

/**
 * Human decision on a split proposal. CONFIRM carries the (possibly edited) items — they
 * must hit zero remaining balance server-side; REJECT carries none and is sticky.
 */
public record SplitReviewCommand(ReviewAction action, Long version, List<ExtractedItem> items) {
}
