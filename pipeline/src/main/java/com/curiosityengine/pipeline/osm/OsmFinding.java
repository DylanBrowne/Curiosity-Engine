package com.curiosityengine.pipeline.osm;

import java.util.Comparator;

/**
 * One disagreement between OpenStreetMap and Wikidata or our names.
 *
 * @param detail what was compared, in words for the person who checks it
 */
record OsmFinding(LinkKey key, FindingKind kind, String detail) {

    /** The order in which a run lists its findings, so that runs compare. */
    static final Comparator<OsmFinding> BY_KEY_AND_KIND =
            Comparator.comparing(OsmFinding::key).thenComparing(OsmFinding::kind);
}
