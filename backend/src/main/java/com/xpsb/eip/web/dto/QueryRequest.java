package com.xpsb.eip.web.dto;

/** POST /api/query body (Phase 4): a single natural-language question about the user's data. */
public record QueryRequest(String question) {
}
