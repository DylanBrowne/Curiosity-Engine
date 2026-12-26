package com.curiosityengine.api.suggestion;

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
    @GetMapping("/api/v1/suggestions/random")
    ResponseEntity<Suggestion> random(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lon,
            @RequestParam(required = false) Double minKm,
            @RequestParam(required = false) Double maxKm) {
        Range range = new Range(lat, lon, minKm, maxKm);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(suggestions.random(range));
    }
}
