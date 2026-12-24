package com.curiosityengine.pipeline.music;

import java.util.List;

/**
 * A venue as MusicBrainz describes it, with what was recorded and held there. All dates are a year, a
 * month or a day as text ("1968", "1968-08", "1968-08-23"), or null. Those of the links are as received,
 * so they can also be unreadable.
 *
 * @param mbid    the ID we asked for, which differs from the record's own if MusicBrainz merged the two
 * @param ended   whether the venue is closed
 * @param endedOn when it closed; null if that is not known
 */
record VenueRecord(String mbid, boolean ended, String endedOn, List<RecordingLink> recordings,
        List<ReleaseLink> releases, List<EventLink> events) {

    /** @param credit null if missing or incomplete */
    record RecordingLink(String begin, String end, Credit credit) {}

    /** The dates say when the release was recorded here, not when it came out. */
    record ReleaseLink(String mbid, String title, String begin, String end) {}

    record EventLink(String mbid, String title, String begin, String end, boolean cancelled) {}
}
