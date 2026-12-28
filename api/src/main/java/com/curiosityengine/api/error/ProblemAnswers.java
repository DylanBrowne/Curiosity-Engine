package com.curiosityengine.api.error;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.http.MediaType;

/**
 * Documents the errors that every request can answer, 400 and 503, as {@code ApiErrors} does. The documentation
 * cannot read them from there, because no handler names its status in an annotation. A request with this annotation
 * must also say its 200, or the documentation leaves that answer out. {@link NotFoundAnswer} adds the 404.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@ApiResponse(responseCode = "400", description = "The request cannot be used. `detail` says why.",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(ref = ProblemAnswers.SCHEMA)))
@ApiResponse(responseCode = "503", description = "No answer can be given at the moment. Try again later.",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(ref = ProblemAnswers.SCHEMA)))
public @interface ProblemAnswers {

    /** Where the documentation describes the body of an error. */
    String SCHEMA = "#/components/schemas/ProblemDetail";
}
