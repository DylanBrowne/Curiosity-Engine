package com.curiosityengine.pipeline.graph;

import java.util.Map;

/**
 * What one graph build produced.
 *
 * @param places            curated items with kind {@code place}
 * @param topics            curated items with kind {@code topic}
 * @param edgesByType       edge count per edge type, including {@code nearby} and {@code recorded_here}
 * @param linksTotal        links from current places in staging that come from a Wikidata property. The artists of
 *                          music moments do not count.
 * @param linksUnresolved   links whose target is neither a curated place nor a curated topic; they
 *                          produce no edge
 * @param summaries         rows in {@code curated.item_summary}
 * @param images            rows in {@code curated.item_image}
 * @param placesWithSummary curated places that have a summary
 * @param placesWithImage   curated places that have an image
 * @param topicsWithSummary curated topics that have a summary
 * @param topicsWithImage   curated topics that have an image
 * @param osm               what the OpenStreetMap layer covers
 * @param reasons           how many places have a music moment, how many a main hook from music or from history and
 *                          how many places with books, and how many topics have books
 * @param suggestions       how many places may be suggested, and why the others may not
 * @param writtenHooks      how many written hooks were published and left out
 */
public record GraphStats(
        int places, int topics, Map<String, Integer> edgesByType, int linksTotal, int linksUnresolved,
        int summaries, int images, int placesWithSummary, int placesWithImage, int topicsWithSummary,
        int topicsWithImage, OsmStats osm, ReasonStats reasons, SuggestionStats suggestions,
        WrittenHookStats writtenHooks) {}
