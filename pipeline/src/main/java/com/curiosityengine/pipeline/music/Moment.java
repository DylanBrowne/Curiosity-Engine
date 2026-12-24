package com.curiosityengine.pipeline.music;

/**
 * One true sentence about what happened at a place.
 *
 * @param credit   whose moment it is; null for an event, and for a release that is credited to a placeholder or
 *                 has no {@linkplain ReleaseRecord#performer performer}
 * @param title    of the release or event; null for a session
 * @param date     null only for a release
 * @param stableId the credit's artist's MusicBrainz ID if there is a credit, else the ID of the release or event
 */
record Moment(MomentKind kind, Credit credit, String title, MomentDate date, String text, String sourceUrl,
        String stableId) {}
