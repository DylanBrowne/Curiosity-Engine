package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Places worth going to near a place, and how many there are. */
record NearbyPlaces(
        @Schema(requiredMode = REQUIRED, description = "Up to 8 places worth going to within 5 km, closest first, "
                + "without the excluded ones. Some of them may be lesser known; then their `hook` is null. Empty if "
                + "there is none, or if all of them are excluded.")
        List<Neighbor> places,
        @Schema(requiredMode = REQUIRED, description = "The number of all places worth going to within 5 km.")
        int total,
        @Schema(requiredMode = REQUIRED, description = "How many of them are neither excluded nor in this "
                + "answer.")
        int remaining) {
}
