package com.curiosityengine.pipeline.graph;

/**
 * The counts of the graph that a build replaces, read before the rebuild. A new graph that has lost too much of one of
 * them is not promoted.
 *
 * @param places      curated items with kind {@code place}
 * @param suggestions places that may be suggested
 */
record Baseline(int places, int suggestions) {}
