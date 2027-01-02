package com.curiosityengine.api.suggestion;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Where all suggested places are. */
record PlacePositions(
        @Schema(requiredMode = REQUIRED, description = "Every suggested place, with a hook or without. The positions come "
                + "from Wikidata (CC0-1.0).")
        List<PlacePosition> places) {
}
