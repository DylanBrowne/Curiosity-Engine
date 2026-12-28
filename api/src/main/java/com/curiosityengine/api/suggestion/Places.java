package com.curiosityengine.api.suggestion;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.curiosityengine.api.page.PlaceCard;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Suggested places in a part of the map, and how many there are. */
record Places(
        @Schema(requiredMode = REQUIRED, description = "Up to 8 of the suggested places in the part of the map, "
                + "spread over it. Some of them may be lesser known; then their `hook` is null. Empty if there are none, "
                + "or if all of them are excluded.")
        List<PlaceCard> places,
        @Schema(requiredMode = REQUIRED, description = "The number of all suggested places in the part of the map.")
        int total,
        @Schema(requiredMode = REQUIRED, description = "How many of them are neither excluded nor in this "
                + "answer.")
        int remaining) {
}
