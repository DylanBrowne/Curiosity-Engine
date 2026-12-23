package com.curiosityengine.pipeline.music;

/**
 * When the venue at a place closed.
 *
 * @param endedOn   a year, a month or a day ("1968", "1968-08", "1968-08-23"), as exact as MusicBrainz knows it
 * @param sourceUrl the MusicBrainz page that says so
 */
record VenueEnd(String endedOn, String sourceUrl) {}
