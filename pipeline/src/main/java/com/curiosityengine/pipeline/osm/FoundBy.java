package com.curiosityengine.pipeline.osm;

import java.util.Locale;

/** Which side named the other, kept because a link both sides agree on is stronger than one. */
enum FoundBy {
    WIKIDATA_CLAIM,
    OSM_TAG;

    /** The name as stored in the database. */
    String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
