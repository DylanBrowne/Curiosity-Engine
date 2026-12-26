package com.curiosityengine.api.suggestion;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.curiosityengine.api.page.Page;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** A place worth suggesting, and how far it is: in kilometres with one decimal, or null without a position. */
record Suggestion(
        @Schema(requiredMode = REQUIRED, description = "The straight-line distance from the given position in "
                + "kilometres with one decimal, not the way by road. Null without a position.")
        @Nullable Double distanceKm,
        @Schema(requiredMode = REQUIRED, description = "The page of the suggested place.")
        Page place) {
}
