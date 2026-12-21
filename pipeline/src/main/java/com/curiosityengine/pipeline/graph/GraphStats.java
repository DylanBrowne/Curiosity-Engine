package com.curiosityengine.pipeline.graph;

import java.util.Map;

/**
 * What one graph build produced.
 *
 * @param places          curated items with kind {@code place}
 * @param topics          curated items with kind {@code topic}
 * @param edgesByType     edge count per edge type, including {@code nearby}
 * @param linksTotal      links from current places in staging
 * @param linksUnresolved links whose target is neither a curated place nor a curated topic; they
 *                        produce no edge
 */
public record GraphStats(
        int places, int topics, Map<String, Integer> edgesByType, int linksTotal, int linksUnresolved) {}
