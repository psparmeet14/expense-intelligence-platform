package com.xpsb.eip.service;

/**
 * Thrown when a request's date range is invalid (e.g. from &gt; to). Part of the
 * {@link BadRequestException} family so the web layer maps it to 400 while a
 * stray IllegalArgumentException from internal code still surfaces as a 500.
 */
public class InvalidDateRangeException extends BadRequestException {

    public InvalidDateRangeException(String message) {
        super(message);
    }
}
