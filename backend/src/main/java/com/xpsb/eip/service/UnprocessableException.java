package com.xpsb.eip.service;

/**
 * Well-formed request whose values violate a domain rule → HTTP 422: a subcategory not
 * valid for the row's category, or an over-long merchant. Same typed-family discipline
 * as {@link BadRequestException}.
 */
public class UnprocessableException extends RuntimeException {

    public UnprocessableException(String message) {
        super(message);
    }
}
