package com.curiosityengine.api.page;

import java.util.List;

/**
 * A way of 2 or 3 links from the item of a page to a place worth visiting. The last step leads to that place. The
 * {@code direction} of a step is read from the item before it: {@code out} if that item states the link.
 */
record Trail(List<Link> steps) {
}
