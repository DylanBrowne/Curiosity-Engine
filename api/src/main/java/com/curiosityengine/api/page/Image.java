package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** A picture, with what its license asks a client to show. */
record Image(
        @Schema(requiredMode = REQUIRED, description = "The address of a version to show on a page, usually a smaller "
                + "one.")
        String thumbUrl,
        @Schema(requiredMode = REQUIRED, description = "The address of the full picture.")
        String originalUrl,
        @Schema(requiredMode = REQUIRED, description = "Who made the picture, as plain text. Null if not named.")
        @Nullable String artist,
        @Schema(requiredMode = REQUIRED, description = "The credit line of the picture, as plain text. Null if it has "
                + "none.")
        @Nullable String credit,
        @Schema(requiredMode = REQUIRED, description = "Whether the license requires naming `artist` or `credit` "
                + "wherever the picture is shown.")
        boolean attributionRequired,
        @Schema(requiredMode = REQUIRED, description = "The page of the picture and its own license.")
        Source source) {
}
