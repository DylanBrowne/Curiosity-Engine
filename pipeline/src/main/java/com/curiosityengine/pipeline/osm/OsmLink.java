package com.curiosityengine.pipeline.osm;

import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * A checked link between a place and a feature.
 *
 * @param main           whether the place's outline and visit info come from this feature
 * @param distanceM      metres from the place's point to the feature, or null if it could not be measured. An invalid
 *                       outline is measured too, although the feature then has no shape
 * @param heldBackReason why the link is too doubtful to show: {@link FindingKind#ID_DISAGREEMENT} or
 *                       {@link FindingKind#TOO_FAR}, or null if it is shown
 */
record OsmLink(LinkKey key, SortedSet<FoundBy> foundBy, boolean main, Double distanceM, FindingKind heldBackReason) {

    OsmLink {
        foundBy = Collections.unmodifiableSortedSet(new TreeSet<>(foundBy));
    }

    boolean heldBack() {
        return heldBackReason != null;
    }
}
