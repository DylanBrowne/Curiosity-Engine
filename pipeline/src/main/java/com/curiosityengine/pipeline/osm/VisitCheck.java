package com.curiosityengine.pipeline.osm;

import java.util.Locale;

/**
 * Whether the visit info of a place's main feature may be shown. Only {@link #NAMES_FIT} and {@link #CONFIRMED} allow
 * it: in doubt the info is hidden.
 */
enum VisitCheck {
    NAMES_FIT,
    CONFIRMED,
    TO_REVIEW,
    REJECTED;

    /** The name as stored in the database. */
    String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
