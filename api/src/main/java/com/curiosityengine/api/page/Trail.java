package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * A way of 2 or 3 links from the item of a page to a place worth visiting. The last step leads to that place. The
 * {@code direction} of a step is read from the item before it: {@code out} if that item states the link.
 */
record Trail(
        @Schema(requiredMode = REQUIRED, description = "The 2 or 3 links in order. The first starts at the item of "
                + "the page, the last leads to the place.")
        List<Link> steps) {
}
