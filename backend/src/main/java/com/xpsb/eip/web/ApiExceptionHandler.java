package com.xpsb.eip.web;

import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.GoneException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.ServiceUnavailableException;
import com.xpsb.eip.service.UnprocessableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps the typed client-error family to HTTP statuses: 400 bad input, 404 unknown
 * resource, 409 state/version conflict, 410 deleted on purpose, 422 domain-rule violation. A JPA optimistic-lock
 * failure at flush (a racing write that slipped past the service's version check) is
 * also a 409. Without these, all would surface as 500s — misreporting client error as
 * server fault.
 *
 * Deliberately scoped to the typed family, NOT the broad IllegalArgumentException:
 * a stray IllegalArgumentException from internal/library code must stay a 500 so
 * real server bugs aren't masked as client errors.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadRequest(BadRequestException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail handleNotFound(NotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(GoneException.class)
    public ProblemDetail handleGone(GoneException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.GONE, ex.getMessage());
    }

    @ExceptionHandler(UnprocessableException.class)
    public ProblemDetail handleUnprocessable(UnprocessableException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "concurrent update detected — re-read the row and retry");
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    public ProblemDetail handleServiceUnavailable(ServiceUnavailableException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }

    /**
     * The model provider failed (Phase 9): a retired model, exhausted credits, a bad key, or a
     * transient error that outlived the retries. That is an upstream outage, not a bug in this
     * service — 503, not 500. The provider's message goes to the log only; the client gets a
     * stable human sentence.
     */
    @ExceptionHandler({NonTransientAiException.class, TransientAiException.class})
    public ProblemDetail handleAiProviderFailure(RuntimeException ex) {
        log.warn("AI provider call failed: {}", ex.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The AI service is unavailable right now — please try again later.");
    }
}
