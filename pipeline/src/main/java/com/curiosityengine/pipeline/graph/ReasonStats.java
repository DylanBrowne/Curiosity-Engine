package com.curiosityengine.pipeline.graph;

/**
 * How many places of one graph build have a reason to go there.
 *
 * @param placesWithMoments curated places with at least one music moment
 * @param musicHooks        curated places whose main hook is a music moment
 */
public record ReasonStats(int placesWithMoments, int musicHooks) {}
