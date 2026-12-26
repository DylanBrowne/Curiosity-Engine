package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** The Wikipedia intro, as plain text. */
record Summary(
        @Schema(requiredMode = REQUIRED, description = "The introduction of the English Wikipedia article, as plain "
                + "text.")
        String text,
        @Schema(requiredMode = REQUIRED, description = "The article and its license.")
        Source source) {
}
