package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * What a map or a list shows of a place, without its whole page. {@code source} covers the name, the description and the
 * position, which come from Wikidata.
 */
public record PlaceCard(
        @Schema(requiredMode = REQUIRED, description = "The Wikidata ID, a Q and a number. `GET /api/v1/items/{qid}` "
                + "answers with its page.")
        String qid,
        @Schema(requiredMode = REQUIRED, description = "The name.")
        String label,
        @Schema(requiredMode = REQUIRED, description = "A short description from Wikidata. Null if it has none.")
        @Nullable String description,
        @Schema(requiredMode = REQUIRED, description = "Where the place is.")
        Location location,
        @Schema(requiredMode = REQUIRED, description = "The reason to go, with its own source and license. Null if "
                + "we know of none, often because little is written about the place.")
        @Nullable Hook hook,
        @Schema(requiredMode = REQUIRED, description = "A picture. Null if we have none whose license allows showing "
                + "it.")
        @Nullable Image image,
        @Schema(requiredMode = REQUIRED, description = "Covers what comes from Wikidata: the name, the description and "
                + "the location.")
        Source source) {
}
