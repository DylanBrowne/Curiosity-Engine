package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** The reason to go, in one or two sentences. */
record Hook(
        @Schema(requiredMode = REQUIRED, description = "`music` for something musical that happened here, `history` "
                + "for a sentence from Wikipedia, `written` for one that AI wrote from the place's Wikipedia article. "
                + "Please tell your readers so: \"Written by AI from the Wikipedia article\", with the link of `source`.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "The reason to go, as plain text: one or two sentences.")
        String text,
        @Schema(requiredMode = REQUIRED, description = "Where the text, or the facts in it, come from.")
        Source source) {
}
