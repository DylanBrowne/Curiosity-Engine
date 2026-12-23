package com.curiosityengine.pipeline.graph;

/**
 * What one graph build has to offer beyond the facts: reasons to go to its places, and books about its places and by its
 * topics.
 *
 * @param placesWithMoments curated places with at least one music moment
 * @param musicHooks        curated places whose main hook is a music moment
 * @param placesWithBooks   curated places with at least one book about them
 * @param topicsWithBooks   curated topics with at least one book they wrote
 */
public record ReasonStats(int placesWithMoments, int musicHooks, int placesWithBooks, int topicsWithBooks) {}
