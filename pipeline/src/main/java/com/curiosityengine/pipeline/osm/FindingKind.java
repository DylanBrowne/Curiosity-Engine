package com.curiosityengine.pipeline.osm;

import java.util.Locale;

/** A way in which OpenStreetMap and Wikidata disagree, listed so that someone can check it by hand. */
enum FindingKind {
    ID_DISAGREEMENT,
    TOO_FAR,
    POINT_OUTSIDE_OUTLINE,
    DIFFERENT_FEATURE,
    CLAIM_NOT_FOUND;

    /** The name as stored in the database. */
    String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
