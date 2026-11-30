package com.xpsb.eip.query;

import java.util.Map;

/**
 * One tool the NL-query LLM invoked, with the parameters it chose — the raw material for the
 * "how I got this" transparency panel (Phase 4). Recorded only for calls that passed
 * validation, so the trace shows the real path to the answer, not the model's false starts.
 */
public record ToolInvocation(String tool, Map<String, Object> params) {
}
