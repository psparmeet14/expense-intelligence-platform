package com.xpsb.eip.web.dto;

/** PATCH /api/transactions/{id}/split result: the parent's new split state + fresh version. */
public record SplitReviewResponse(String txnId, Long version, String splitStatus) {
}
