package com.curiosityengine.pipeline.wikidata;

/**
 * The Wikidata item of a music artist, with what is needed to choose between moments.
 *
 * @param sitelinks how many wiki pages the item has, a rough measure of how well known the artist is
 * @param diedYear  null when unknown, which includes the living
 */
public record ArtistItem(String qid, int sitelinks, Integer diedYear) {}
