package com.curiosityengine.pipeline.osm;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * One OpenStreetMap feature as read from a snapshot.
 *
 * @param featureId the kind's letter and the number, such as {@code w123}
 * @param geometry  GeoJSON geometry as text, or null if the shape is {@link Shape#NONE}
 * @param payload   the whole feature as a GeoJSON object, which is what we store raw
 */
record OsmFeature(String featureId, OsmType type, long osmId, int version, SortedMap<String, String> tags,
        Shape shape, String geometry, String payload) {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    /** Keys that mark a feature as a line, so that a closed one is a loop and not an area. */
    private static final List<String> LINEAR_KEYS = List.of("highway", "railway", "waterway", "barrier");

    OsmFeature {
        tags = Collections.unmodifiableSortedMap(new TreeMap<>(tags));
    }

    /** The Wikidata items the {@code wikidata} tag names. Parts that are not a QID are left out. */
    SortedSet<String> wikidataQids() {
        SortedSet<String> qids = new TreeSet<>();
        Arrays.stream(tags.getOrDefault("wikidata", "").split(";"))
                .map(String::strip)
                .filter(part -> QID.matcher(part).matches())
                .forEach(qids::add);
        return qids;
    }

    OsmFeature withoutGeometry() {
        return new OsmFeature(featureId, type, osmId, version, tags, Shape.NONE, null, payload);
    }

    /**
     * Picks one of two exports of the same feature. An area beats a line, except for a linear feature
     * without {@code area=yes}, such as a loop trail, which keeps its line. The argument order never
     * matters.
     */
    static OsmFeature preferred(OsmFeature a, OsmFeature b) {
        if (a.shape == b.shape) {
            return a.payload.compareTo(b.payload) <= 0 ? a : b;
        }
        OsmFeature first = a.shape.compareTo(b.shape) < 0 ? a : b;
        OsmFeature second = first == a ? b : a;
        boolean keepsLine = first.shape == Shape.AREA && second.shape == Shape.LINE && second.isLinear();
        return keepsLine ? second : first;
    }

    private boolean isLinear() {
        return LINEAR_KEYS.stream().anyMatch(tags::containsKey) && !"yes".equals(tags.get("area"));
    }
}
