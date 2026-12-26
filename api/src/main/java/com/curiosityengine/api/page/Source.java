package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Where a part of a page comes from, so that a client can credit it. */
record Source(
        @Schema(requiredMode = REQUIRED, description = "The name of the source, to show as the credit.")
        String name,
        @Schema(requiredMode = REQUIRED, description = "The page at the source that the part comes from.")
        String url,
        @Schema(requiredMode = REQUIRED, description = "The license, such as `CC0-1.0`, `CC-BY-SA-4.0` or `ODbL-1.0`, "
                + "or the name of a picture's license. `none-named` if the source names none.")
        String license,
        @Schema(requiredMode = REQUIRED, description = "The address of the license text. Null for `none-named` and "
                + "for some pictures.")
        @Nullable String licenseUrl) {
}
