package com.xpsb.eip.service;

/**
 * Client-input error that must surface as HTTP 400. A distinct family (see the
 * subtypes) so the web advice maps ONLY these to 400 — a stray plain
 * RuntimeException/IllegalArgumentException from internal or library code stays
 * a 500, surfacing real server bugs instead of masking them as client errors.
 */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
