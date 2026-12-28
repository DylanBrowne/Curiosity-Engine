package com.curiosityengine.api.page;

import com.curiosityengine.api.error.NotFoundAnswer;
import com.curiosityengine.api.error.ProblemAnswers;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ItemController {

    private final PageService pages;

    ItemController(PageService pages) {
        this.pages = pages;
    }

    /** The ID is checked before the database is asked. The page is not to be kept: its places nearby differ each time. */
    @Operation(summary = "The page of a place or topic",
            description = "The places in `nearby` are picked anew at each request.")
    @ApiResponse(responseCode = "200", description = "The page.")
    @ProblemAnswers
    @NotFoundAnswer
    @GetMapping("/api/v1/items/{qid}")
    ResponseEntity<Page> item(@Parameter(description = "The Wikidata ID of the item: a Q and a number.", example = "Q5317")
            @PathVariable String qid) {
        String id = ItemIds.one(qid);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pages.page(id));
    }

    /** The IDs are checked before the database is asked. The answer is not to be kept: the next one differs. */
    @Operation(summary = "Other places near a place",
            description = "They are picked as in `nearby` of its page, without those in `exclude`. The `source` of "
                    + "the item's page covers their names, positions and distances.")
    @ApiResponse(responseCode = "200", description = "The places, and how many there are.")
    @ProblemAnswers
    @NotFoundAnswer
    @GetMapping("/api/v1/items/{qid}/nearby")
    ResponseEntity<NearbyPlaces> nearby(
            @Parameter(description = "The Wikidata ID of the item: a Q and a number.", example = "Q5317")
            @PathVariable String qid,
            @Parameter(description = "The IDs of places to leave out, such as those already shown: at most 400, "
                    + "separated by commas.", example = "Q1384356,Q5526323")
            @RequestParam(required = false) String exclude) {
        String id = ItemIds.one(qid);
        List<String> shown = ItemIds.list("exclude", exclude);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pages.nearby(id, shown));
    }
}
