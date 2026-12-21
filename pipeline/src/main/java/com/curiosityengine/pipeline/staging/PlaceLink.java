package com.curiosityengine.pipeline.staging;

/**
 * A statement from a place to another item.
 *
 * @param property  the Wikidata property, e.g. P84 (architect); always a key of {@link LinkProperties#EDGE_TYPES}
 * @param targetQid the item the statement points to
 */
public record PlaceLink(String property, String targetQid) {}
