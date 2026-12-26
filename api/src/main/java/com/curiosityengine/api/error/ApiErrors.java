package com.curiosityengine.api.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every failure into a problem answer. A 503 or a 500 never carries the exception's own text, which can hold SQL
 * and table names. A 404 carries the text of our own exception, and Spring's own 4xx answers carry Spring's text, which
 * can repeat the value of a parameter. The cause of a 503 or 500 goes to the log, and the request's address does not,
 * because it can hold a position.
 */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(ItemNotFoundException.class)
    ProblemDetail itemNotFound(ItemNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /**
     * No connection, a failed query, or out of time. Most pass by themselves. Some do not, such as a missing table or
     * right, and the log tells which one it was.
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail dataUnavailable(RuntimeException e) {
        log.warn("The data could not be read", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The data cannot be read at the moment. Please try again.");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("A request failed", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong here.");
    }

    /** Spring's own failures pass here. Those that are the server's fault would otherwise leave no trace. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("A request failed", e);
        }
        return super.handleExceptionInternal(e, body, headers, status, request);
    }
}
