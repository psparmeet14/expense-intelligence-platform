package com.xpsb.eip.web.dto;

/**
 * PATCH /api/transactions/{id}/subcategory body (Phase 13.4). {@code itemId} names one item of a
 * split entry; null means the entry itself.
 */
public record SubcategoryRequest(Long version, Long itemId, String subcategory) {
}
