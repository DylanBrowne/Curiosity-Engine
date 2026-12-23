package com.curiosityengine.pipeline.osm;

/**
 * One disagreement between OpenStreetMap and Wikidata.
 *
 * @param detail what was compared, in words for the person who checks it
 */
record OsmFinding(LinkKey key, FindingKind kind, String detail) {}
