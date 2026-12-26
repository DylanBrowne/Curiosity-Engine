package com.curiosityengine.api.error;

import com.curiosityengine.api.suggestion.InvalidRangeException;
import com.curiosityengine.api.suggestion.NoPlaceInRangeException;
import com.curiosityengine.api.suggestion.NoSuggestionsException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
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
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every failure into a problem answer that is not to be kept, because the next try may succeed. A 503 or a 500
 * never carries the exception's own text, which can hold SQL and table names. A 400 or a 404 carries the text of our own
 * exception, and Spring's other 4xx answers carry Spring's text. A position is private: no answer repeats one, and
 * neither the request's address nor a position goes to the log. A 503 or a 500 leaves a line in the log, with its cause
 * where there is one.
 */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler({ItemNotFoundException.class, NoPlaceInRangeException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException e) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidRangeException.class)
    ResponseEntity<ProblemDetail> invalidRange(InvalidRangeException e) {
        return problem(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /**
     * Tomcat could not read the parameters, for example because of a broken percent code. Its message quotes the value,
     * so it is neither shown nor logged.
     */
    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<ProblemDetail> unreadableParameters(InvalidParameterException e) {
        return problem(HttpStatusCode.valueOf(e.getErrorCode()),
                "The parameters cannot be read. Check how the address is encoded.");
    }

    @ExceptionHandler(NoSuggestionsException.class)
    ResponseEntity<ProblemDetail> noSuggestions(NoSuggestionsException e) {
        log.warn("No place may be suggested. Check the last build of the graph.");
        return problem(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    /**
     * No connection, a failed query, or out of time. Most pass by themselves. Some do not, such as a missing table or
     * right, and the log tells which one it was.
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> dataUnavailable(RuntimeException e) {
        log.warn("The data could not be read", e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "The data cannot be read at the moment. Please try again.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e) {
        log.error("A request failed", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong here.");
    }

    /** A parameter that should be a number and is none. Spring's own text would repeat the value. */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException e, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status,
                "The parameter '" + e.getPropertyName() + "' must be a number.");
        return handleExceptionInternal(e, body, headers, status, request);
    }

    /** Nothing is at the address. Spring's own text would repeat the path, which may hold a mistyped position. */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException e, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, "There is nothing at this address.");
        return handleExceptionInternal(e, body, headers, status, request);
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

    /** Every answer to one of Spring's own failures is made here. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        return ResponseEntity.status(status).headers(headers).cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String detail) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
