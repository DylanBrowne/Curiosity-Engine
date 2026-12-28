package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * A place worth going to near the place of a page, as the crow flies. The distance comes from the positions of the two.
 */
record Neighbor(
        @Schema(requiredMode = REQUIRED, description = "The place close by.")
        SmallItem item,
        @Schema(requiredMode = REQUIRED, description = "Where it is.")
        Location location,
        @Schema(requiredMode = REQUIRED, description = "The straight-line distance from the place of this page in "
                + "meters, not the way by road.")
        int distanceMeters,
        @Schema(requiredMode = REQUIRED, description = "The reason to go there, with its own source and license. Null if "
                + "we know of none, often because little is written about the place.")
        @Nullable Hook hook) {
}
