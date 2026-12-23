package com.curiosityengine.pipeline.graph;

/**
 * What the OpenStreetMap layer of one graph build covers. Each place counts once, also when it shares a
 * feature with another place.
 *
 * @param placesWithLink      curated places with at least one link
 * @param placesWithOutline   curated places whose main feature is an area. A line or a point is no outline.
 * @param placesWithVisitInfo curated places whose main feature has opening hours, a website, wheelchair access
 *                            or any part of an address
 */
public record OsmStats(int placesWithLink, int placesWithOutline, int placesWithVisitInfo) {}
