package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** A postal address. There is one only if the street is known; any other field may be null. */
record Address(
        @Schema(requiredMode = REQUIRED, description = "The house number. Null if not known.")
        @Nullable String houseNumber,
        @Schema(requiredMode = REQUIRED, description = "The street.")
        String street,
        @Schema(requiredMode = REQUIRED, description = "The unit, such as a suite. Null if not known.")
        @Nullable String unit,
        @Schema(requiredMode = REQUIRED, description = "The city. Null if not known.")
        @Nullable String city,
        @Schema(requiredMode = REQUIRED, description = "The state. Null if not known.")
        @Nullable String state,
        @Schema(requiredMode = REQUIRED, description = "The postal code. Null if not known.")
        @Nullable String postcode) {
}
