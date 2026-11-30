package com.xpsb.eip.service;

/** Addressed resource doesn't exist → HTTP 404. Same typed-family discipline as {@link BadRequestException}. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
