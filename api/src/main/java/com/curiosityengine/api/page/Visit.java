package com.curiosityengine.api.page;

import java.time.Instant;

/**
 * What a visitor needs, the one part of a page that comes from OpenStreetMap. It is under another license than the
 * rest, so nothing else comes in here and nothing from here goes anywhere else (ADR 0004). {@code snapshotAt} says how
 * old the data is.
 */
record Visit(
        String name,
        Address address,
        String website,
        String wheelchair,
        Instant snapshotAt,
        Source source) {
}
