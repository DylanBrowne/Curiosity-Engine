package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.error.NotFoundAnswer;
import com.curiosityengine.api.error.ProblemAnswers;
import com.curiosityengine.api.page.ItemIds;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.List;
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
    @NotFoundAnswer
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

    /**
     * The section and then the IDs are checked before the database is asked. The answer is not to be kept: the next one
     * differs, and the section says roughly where the reader is.
     */
    @Operation(summary = "Places worth suggesting in a part of the map",
            description = "Up to 8 of the suggested places in a part of the map, or of all without its sides. How they "
                    + "are picked may change.")
    @ApiResponse(responseCode = "200", description = "The places, and how many there are.")
    @ProblemAnswers
    @GetMapping("/api/v1/suggestions")
    ResponseEntity<Places> inSection(
            @Parameter(description = "The western side, a longitude from -180 to 180, less than `east`. Give all four "
                    + "sides or none.", example = "-122.4")
            @RequestParam(required = false) Double west,
            @Parameter(description = "The southern side, a latitude from -90 to 90, less than `north`.",
                    example = "47.5")
            @RequestParam(required = false) Double south,
            @Parameter(description = "The eastern side, a longitude from -180 to 180.", example = "-122.2")
            @RequestParam(required = false) Double east,
            @Parameter(description = "The northern side, a latitude from -90 to 90.", example = "47.7")
            @RequestParam(required = false) Double north,
            @Parameter(description = "The ID of a place that comes first, as one of the 8. It is ignored if the place "
                    + "is not suggested or lies outside the part of the map.", example = "Q5317")
            @RequestParam(required = false) String include,
            @Parameter(description = "The IDs of places to leave out, such as those already shown: at most 400, "
                    + "separated by commas. The place of `include` comes all the same.", example = "Q1384356,Q5526323")
            @RequestParam(required = false) String exclude) {
        Section section = new Section(west, south, east, north);
        String wanted = ItemIds.optional("include", include);
        List<String> shown = ItemIds.list("exclude", exclude);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(suggestions.inSection(section, wanted, shown));
    }

    /**
     * All of them and not those of a part of the map, so that the reader can move the map without telling us where they
     * look (ADR 0014).
     */
    @Operation(summary = "Where all places worth suggesting are",
            description = "The ID and the position of every suggested place, for the points of a map. Nothing is picked and "
                    + "nothing is left out.")
    @ApiResponse(responseCode = "200", description = "The places with their positions.")
    @ProblemAnswers
    @GetMapping("/api/v1/suggestions/positions")
    ResponseEntity<PlacePositions> positions() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(suggestions.positions());
    }
}
