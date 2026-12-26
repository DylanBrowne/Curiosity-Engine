package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What a visitor needs, the one part of a page that comes from OpenStreetMap. It is under another license than the
 * rest, so nothing else comes in here and nothing from here goes anywhere else (ADR 0004). {@code snapshotAt} says how
 * old the data is.
 */
record Visit(
        @Schema(requiredMode = REQUIRED, description = "The name in OpenStreetMap. Null if it has none there.")
        @Nullable String name,
        @Schema(requiredMode = REQUIRED, description = "The postal address. Null if the street is not known.")
        @Nullable Address address,
        @Schema(requiredMode = REQUIRED, description = "The website, an `http` or `https` address. Null if not known.")
        @Nullable String website,
        @Schema(requiredMode = REQUIRED, description = "Wheelchair access: `yes`, `limited`, `no`, or `designated` "
                + "(made for wheelchair users). Null if not known.")
        @Nullable String wheelchair,
        @Schema(requiredMode = REQUIRED, description = "How old the OpenStreetMap data is: the time of the oldest "
                + "extract in use. Null if not known.")
        @Nullable Instant snapshotAt,
        @Schema(requiredMode = REQUIRED, description = "The OpenStreetMap entry and its license.")
        Source source) {
}
