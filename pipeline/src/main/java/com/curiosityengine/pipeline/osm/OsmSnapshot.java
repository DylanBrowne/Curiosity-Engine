package com.curiosityengine.pipeline.osm;

import java.time.Instant;
import java.util.SortedMap;

/**
 * What one run read from an extract.
 *
 * @param snapshotAt the time the data is from, as the extract states it
 * @param features   the wanted features by feature ID
 */
record OsmSnapshot(Instant snapshotAt, SortedMap<String, OsmFeature> features) {
}
