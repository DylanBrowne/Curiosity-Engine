package com.curiosityengine.pipeline.osm;

/**
 * Names of the files in a run folder. {@code docker/osmium/filter-extract.sh} uses the same names,
 * so change both together.
 */
final class FilterFiles {

    /** Input: a line of the GeoJSON export is kept if it contains one of these lines. */
    static final String FEATURE_PATTERNS = "feature-patterns.txt";

    /** Input: the same for the relations in osmium's text format. */
    static final String RELATION_PATTERNS = "relation-patterns.txt";

    /** Output: the kept features, one GeoJSON object per line. */
    static final String FEATURES = "features.geojsonl";

    /** Output: the kept relations in osmium's text format (OPL). It has those that osmium cannot draw. */
    static final String RELATIONS = "relations.opl";

    /** Output: the time of the snapshot, as the extract states it. */
    static final String SNAPSHOT = "snapshot.txt";

    private FilterFiles() {}
}
