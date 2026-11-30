package com.xpsb.eip.advisor;

import java.util.Map;

/**
 * One rule-generated finding in the monthly review — computed fully before any LLM sees
 * it. {@code title} states the finding with its numbers; {@code figures} carries the same
 * values structured for the UI. {@code severity} is info | warn | alert.
 */
public record Insight(String type, String severity, String title, Map<String, Object> figures) {
}
