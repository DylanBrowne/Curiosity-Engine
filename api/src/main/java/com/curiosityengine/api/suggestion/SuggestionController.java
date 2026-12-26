package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.error.ProblemAnswers;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SuggestionController {

    private final SuggestionService suggestions;

    SuggestionController(SuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    /**
     * The range is checked before the database is asked. The answer is not to be kept: the next one differs, and it
     * says how far away the reader is.
     */
    @Operation(summary = "A random place worth suggesting",
            description = "One of the suggested places in the range, or of all without a position. How it is picked "
                    + "may change. The same place can come again.")
    @ApiResponse(responseCode = "200", description = "The place, and how far it is.")
    @ProblemAnswers
    @GetMapping("/api/v1/suggestions/random")
    ResponseEntity<Suggestion> random(
            @Parameter(description = "Your latitude, -90 to 90. Only together with `lon`.", example = "47.608")
            @RequestParam(required = false) Double lat,
            @Parameter(description = "Your longitude, -180 to 180. Only together with `lat`.", example = "-122.335")
            @RequestParam(required = false) Double lon,
            @Parameter(description = "At least this many kilometers away in a straight line, not negative. "
                    + "Needs a position.")
            @RequestParam(required = false) Double minKm,
            @Parameter(description = "At most this many kilometers away in a straight line, not below `minKm`. "
                    + "Needs a position.")
            @RequestParam(required = false) Double maxKm) {
        Range range = new Range(lat, lon, minKm, maxKm);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(suggestions.random(range));
    }
}
