package com.xpsb.eip.categorization.audit;

import java.time.Instant;

/**
 * Run metadata for the report header. {@code limit} is {@code null} when the audit ran
 * over all expense rows (no {@code --limit}).
 */
public record AuditRunInfo(Instant generatedAt, String model, Integer limit) {
}
