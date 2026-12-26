package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** The one sentence that is the reason to go. */
record Hook(
        @Schema(requiredMode = REQUIRED, description = "`music` for something musical that happened here, `history` "
                + "for a sentence from Wikipedia.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "One sentence, as plain text.")
        String text,
        @Schema(requiredMode = REQUIRED, description = "Where the sentence comes from.")
        Source source) {
}
