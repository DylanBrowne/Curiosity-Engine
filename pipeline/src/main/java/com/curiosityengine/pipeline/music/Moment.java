package com.curiosityengine.pipeline.music;

/**
 * One true sentence about what happened at a place.
 *
 * @param credit   null for an event, and for a release that names no real artist
 * @param title    of the release or event; null for a session
 * @param date     null only for a release
 * @param stableId the first artist's MusicBrainz ID if there is a credit, else the ID of the release or event
 */
record Moment(MomentKind kind, Credit credit, String title, MomentDate date, String text, String sourceUrl,
        String stableId) {}
