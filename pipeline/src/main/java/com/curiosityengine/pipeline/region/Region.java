package com.curiosityengine.pipeline.region;

import java.net.URI;

/**
 * A geographic area the pipeline ingests.
 *
 * @param code          stable identifier used on the command line and stored on every row, e.g. {@code puget-sound}
 * @param tileDegrees   tile size for splitting discovery queries; shrink it if Wikidata queries time out
 * @param osmExtractUrl address of the latest OpenStreetMap extract covering the region, or null if it has none
 */
public record Region(String code, String displayName, BoundingBox bounds, double tileDegrees, URI osmExtractUrl) {}
