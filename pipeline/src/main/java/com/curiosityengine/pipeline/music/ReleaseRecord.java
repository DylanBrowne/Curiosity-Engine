package com.curiosityengine.pipeline.music;

/**
 * A release as its own MusicBrainz record describes it. Only this record says whether the release is
 * official: inside a venue's record the status is always empty.
 *
 * @param mbid   the ID we asked for, which differs from the record's own if MusicBrainz merged the two
 * @param title  null if missing
 * @param status such as "Official" or "Bootleg"; null if unknown
 * @param credit null if missing or incomplete
 */
record ReleaseRecord(String mbid, String title, String status, Credit credit) {}
