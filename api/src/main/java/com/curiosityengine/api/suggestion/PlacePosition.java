package com.curiosityengine.api.suggestion;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** As little as a dot on a map needs. The numbers stand in the record itself, as there are very many of them. */
record PlacePosition(
        @Schema(requiredMode = REQUIRED, description = "The Wikidata ID, a Q and a number. `GET /api/v1/items/{qid}` "
                + "answers with its page.")
        String qid,
        @Schema(requiredMode = REQUIRED, description = "Latitude in degrees (WGS 84), with 5 decimals, which is about "
                + "a meter.")
        double lat,
        @Schema(requiredMode = REQUIRED, description = "Longitude in degrees (WGS 84), with 5 decimals.")
        double lon) {
}
