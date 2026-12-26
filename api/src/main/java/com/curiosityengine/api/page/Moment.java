package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Something musical that happened at a place. {@code on} is a day or only a year, as exact as the record is. */
record Moment(
        @Schema(requiredMode = REQUIRED, description = "`release` for a published recording made here at least in "
                + "part, `session` for a recording session, `event` for an event held here.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "What happened, ready to show: a sentence, or for an event "
                + "its name and date.")
        String text,
        @Schema(requiredMode = REQUIRED, description = "The name of the artist. Null for an event, and for a release "
                + "without a named performer.")
        @Nullable String artistName,
        @Schema(requiredMode = REQUIRED, description = "The Wikidata ID of the artist, if we have a page for them. "
                + "Null if not.")
        @Nullable String artistQid,
        @Schema(requiredMode = REQUIRED, description = "The title of the release or event. Null for a session.")
        @Nullable String title,
        @Schema(requiredMode = REQUIRED, description = "When: a day such as `1969-05-17`, or only a year. For a span "
                + "of time, its first year. Null if not known.")
        @Nullable String on,
        @Schema(requiredMode = REQUIRED, description = "Where the record comes from.")
        Source source) {
}
