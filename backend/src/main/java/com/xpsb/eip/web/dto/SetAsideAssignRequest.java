package com.xpsb.eip.web.dto;

/** {@code PATCH /api/transactions/{id}/set-aside} (Phase 13.3); {@code setAsideId} null = from the month. */
public record SetAsideAssignRequest(Long setAsideId) {}
