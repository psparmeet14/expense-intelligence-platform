package com.xpsb.eip.query;

import java.util.List;

/**
 * The answer to a natural-language query plus the validated tool trace that produced it
 * (Phase 4). {@code toolsUsed} powers the "how I got this" transparency panel and is the
 * audit trail proving every figure came from a tool, not the model's imagination.
 */
public record NlQueryResult(String answer, List<ToolInvocation> toolsUsed) {
}
