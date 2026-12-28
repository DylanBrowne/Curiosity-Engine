package com.curiosityengine.api.page;

import com.curiosityengine.api.error.NotFoundAnswer;
import com.curiosityengine.api.error.ProblemAnswers;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ItemController {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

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
        if (!QID.matcher(qid).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "An item ID is a Q and a number, for example Q5317.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pages.page(qid));
    }
}
