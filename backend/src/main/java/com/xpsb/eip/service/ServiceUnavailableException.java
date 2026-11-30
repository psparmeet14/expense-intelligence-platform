package com.xpsb.eip.service;

/**
 * A capability the endpoint exists for isn't available in this deployment mode → HTTP 503.
 * Used by the NL-query endpoint when the app was booted without the live profile (no LLM),
 * so callers get an honest "temporarily unavailable" instead of a 500.
 */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
