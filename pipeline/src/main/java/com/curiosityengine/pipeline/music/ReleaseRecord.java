package com.curiosityengine.pipeline.music;

/**
 * A release as its own MusicBrainz record describes it. Only this record says whether the release is
 * official, who is on its recordings and where else it was recorded. A venue's record does not.
 *
 * @param mbid          the ID we asked for, which differs from the record's own if MusicBrainz merged the two
 * @param title         null if missing
 * @param status        such as "Official" or "Bootleg"; null if unknown
 * @param credit        everyone the release is credited to, which can be its writers; null if missing or incomplete
 * @param performer     the same credit, but counting the first of its artists who is also credited on one of the
 *                      release's recordings. Null if none is, or if several artists are credited and
 *                      {@code severalPlaces} is true: the record does not say who played where.
 * @param severalPlaces whether it was recorded at more than one place, so only partly at each
 */
record ReleaseRecord(String mbid, String title, String status, Credit credit, Credit performer,
        boolean severalPlaces) {}
