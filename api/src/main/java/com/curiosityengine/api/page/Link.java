package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One link between the item of a page and another. {@code direction} says how to read {@code relation}: {@code out} if
 * the page's item states it, as in "its architect is that one", {@code in} if the other item does.
 */
record Link(
        @Schema(requiredMode = REQUIRED, description = "What the link says, read with `direction`: `recorded_here` "
                + "(the artist recorded at the place), `architect`, `creator`, `named_after`, `commemorates`, "
                + "`main_subject`, `genre`, `architectural_style`, `part_of`, or `nearby` (close by, only in trails).")
        String relation,
        @Schema(requiredMode = REQUIRED, description = "`out` if the item before states the link, as in \"its "
                + "architect is that one\", `in` if the linked `item` does. The item before is that of the page, or "
                + "in a trail that of the step before.")
        String direction,
        @Schema(requiredMode = REQUIRED, description = "The item that the link leads to.")
        SmallItem item,
        @Schema(requiredMode = REQUIRED, description = "Where the link comes from. It does not cover the name and "
                + "description of `item`: the page's `source` does.")
        Source source) {
}
