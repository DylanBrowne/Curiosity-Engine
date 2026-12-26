package com.curiosityengine.api.page;

/** A place close to the place of a page, as the crow flies. The distance comes from the positions of the two. */
record Neighbor(SmallItem item, int distanceMeters) {
}
