package com.xpsb.eip.service;

/**
 * What the request is about was here and has been deleted on purpose → HTTP 410, so the sender can
 * stop trying. Same typed-family discipline as {@link BadRequestException}.
 */
public class GoneException extends RuntimeException {

    public GoneException(String message) {
        super(message);
    }
}
