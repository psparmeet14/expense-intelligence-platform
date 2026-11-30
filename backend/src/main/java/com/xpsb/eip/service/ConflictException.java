package com.xpsb.eip.service;

/**
 * The request conflicts with the row's current state → HTTP 409: a stale optimistic-lock
 * version, or an action on a row that isn't {@code PENDING_REVIEW}. Same typed-family
 * discipline as {@link BadRequestException}.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
