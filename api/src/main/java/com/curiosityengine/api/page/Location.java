package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

record Location(
        @Schema(requiredMode = REQUIRED, description = "Latitude in degrees (WGS 84).")
        double lat,
        @Schema(requiredMode = REQUIRED, description = "Longitude in degrees (WGS 84).")
        double lon) {
}
