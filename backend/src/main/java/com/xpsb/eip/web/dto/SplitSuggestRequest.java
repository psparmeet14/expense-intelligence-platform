package com.xpsb.eip.web.dto;

/**
 * POST /api/split/suggest body (Phase 5 fast-follow). No amount on purpose — the extractor
 * parses only what the text states and never sees the total; the client checks the sum gate.
 */
public record SplitSuggestRequest(String description, String category) {
}
