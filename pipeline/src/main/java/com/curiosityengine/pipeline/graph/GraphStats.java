package com.curiosityengine.pipeline.graph;

import java.util.Map;

/**
 * What one graph build produced.
 *
 * @param places            curated items with kind {@code place}
 * @param topics            curated items with kind {@code topic}
 * @param edgesByType       edge count per edge type, including {@code nearby}
 * @param linksTotal        links from current places in staging
 * @param linksUnresolved   links whose target is neither a curated place nor a curated topic; they
 *                          produce no edge
 * @param summaries         rows in {@code curated.item_summary}
 * @param images            rows in {@code curated.item_image}
 * @param placesWithSummary curated places that have a summary
 * @param placesWithImage   curated places that have an image
 * @param topicsWithSummary curated topics that have a summary
 * @param topicsWithImage   curated topics that have an image
 * @param osm               what the OpenStreetMap layer covers
 */
public record GraphStats(
        int places, int topics, Map<String, Integer> edgesByType, int linksTotal, int linksUnresolved,
        int summaries, int images, int placesWithSummary, int placesWithImage, int topicsWithSummary,
        int topicsWithImage, OsmStats osm) {}
