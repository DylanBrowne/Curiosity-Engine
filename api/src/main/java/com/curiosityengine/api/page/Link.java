package com.curiosityengine.api.page;

/**
 * One link between the item of a page and another. {@code direction} says how to read {@code relation}: {@code out} if
 * the page's item states it, as in "its architect is that one", {@code in} if the other item does.
 */
record Link(String relation, String direction, SmallItem item, Source source) {
}
