package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * An item that a page only names, to lead there. {@code hasContent} says whether its own page has something to read,
 * look at or hear. There is no picture, because a picture must come with its credit.
 */
record SmallItem(
        @Schema(requiredMode = REQUIRED, description = "The Wikidata ID, a Q and a number. `GET /api/v1/items/{qid}` "
                + "answers with its page.")
        String qid,
        @Schema(requiredMode = REQUIRED, description = "`place` if it has a location, `topic` if not, such as a "
                + "person or a style.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "The name.")
        String label,
        @Schema(requiredMode = REQUIRED, description = "A short description from Wikidata. Null if it has none.")
        @Nullable String description,
        @Schema(requiredMode = REQUIRED, description = "Whether its page has a summary, a picture, music or books.")
        boolean hasContent) {
}
