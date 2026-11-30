package com.xpsb.eip.categorization;

/**
 * Where an enrichment came from. {@code RULE} = a deterministic {@code merchant_map}
 * hit (zero tokens, confidence 1.0); {@code LLM} = the model fallback on a rule miss;
 * {@code HUMAN} = set by a person through the review write path (Task 3).
 */
public enum Source {
    RULE,
    LLM,
    HUMAN
}
