package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A book about a place, or written by a person, as {@code relation} says. */
record Book(
        @Schema(requiredMode = REQUIRED, description = "The title.")
        String title,
        @Schema(requiredMode = REQUIRED, description = "The names of the authors, at least one.")
        List<String> authors,
        @Schema(requiredMode = REQUIRED, description = "The year the book was first published. Null if not known.")
        @Nullable Integer firstPublishYear,
        @Schema(requiredMode = REQUIRED, description = "`about_place` for a book about this place (a town, county or "
                + "other area), `written_by` for a book by the person of this page.")
        String relation,
        @Schema(requiredMode = REQUIRED, description = "Where the facts about the book come from.")
        Source source) {
}
