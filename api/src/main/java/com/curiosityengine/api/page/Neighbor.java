package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** A place close to the place of a page, as the crow flies. The distance comes from the positions of the two. */
record Neighbor(
        @Schema(requiredMode = REQUIRED, description = "The place close by.")
        SmallItem item,
        @Schema(requiredMode = REQUIRED, description = "The straight-line distance from the place of this page in "
                + "metres, not the way by road.")
        int distanceMeters) {
}
