package com.curiosityengine.pipeline.region;

/**
 * A geographic area the pipeline ingests.
 *
 * @param code        stable identifier used on the command line and stored on every row, e.g. {@code puget-sound}
 * @param tileDegrees tile size for splitting discovery queries; shrink it if Wikidata queries time out
 */
public record Region(String code, String displayName, BoundingBox bounds, double tileDegrees) {}
