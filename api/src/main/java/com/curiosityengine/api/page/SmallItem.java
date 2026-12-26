package com.curiosityengine.api.page;

/**
 * An item that a page only names, to lead there. {@code hasContent} says whether its own page has something to read,
 * look at or hear. There is no picture, because a picture must come with its credit.
 */
record SmallItem(String qid, String kind, String label, String description, boolean hasContent) {
}
