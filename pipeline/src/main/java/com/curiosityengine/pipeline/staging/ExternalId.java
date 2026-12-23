package com.curiosityengine.pipeline.staging;

/**
 * An item's ID in another catalog, as Wikidata states it.
 *
 * @param property the Wikidata property that carries the ID, e.g. P1004 (MusicBrainz place ID)
 * @param value    the ID itself
 */
public record ExternalId(String property, String value) {}
