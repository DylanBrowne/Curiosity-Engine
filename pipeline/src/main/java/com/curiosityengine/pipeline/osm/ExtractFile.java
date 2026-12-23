package com.curiosityengine.pipeline.osm;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;

/**
 * A verified OpenStreetMap extract in the cache.
 *
 * @param sourceUrl  the dated address it came from, never the {@code latest} one
 * @param md5        checksum of the file, in lower case
 * @param obtainedAt when this run downloaded the file, or verified the copy it already had
 */
record ExtractFile(Path path, URI sourceUrl, String md5, Instant obtainedAt) {}
