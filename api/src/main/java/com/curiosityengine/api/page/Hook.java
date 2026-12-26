package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** The reason to go, in one or two sentences. */
record Hook(
        @Schema(requiredMode = REQUIRED, description = "`music` for something musical that happened here, `history` "
                + "for a sentence from Wikipedia.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "The reason to go, as plain text: one or two sentences.")
        String text,
        @Schema(requiredMode = REQUIRED, description = "Where the text, or the facts in it, come from.")
        Source source) {
}
