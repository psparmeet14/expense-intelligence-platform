package com.xpsb.eip.web.dto;

import com.xpsb.eip.query.ToolInvocation;

import java.util.List;

/**
 * POST /api/query response (Phase 4): the answer text plus the validated tool trace that
 * produced it ("how I got this"). Each {@link ToolInvocation} serializes as {tool, params}.
 */
public record QueryResponse(String answer, List<ToolInvocation> toolsUsed) {
}
