package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.music.VenueRecord.EventLink;
import com.curiosityengine.pipeline.music.VenueRecord.RecordingLink;
import com.curiosityengine.pipeline.music.VenueRecord.ReleaseLink;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads the raw venue and release records from MusicBrainz. No I/O, and no judgment about what is worth
 * showing: that is {@link MomentBuilder}'s. Any field can be null or missing.
 */
@Component
class VenueParser {

    private final ObjectMapper mapper;

    VenueParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Only what was recorded or held at the venue is read, not what was mixed or mastered there. A recording or
     * release link with an attribute, such as "additional", is left out, because only a part was made there. So is
     * a release or event without an ID or a title, because it could not be linked or named.
     *
     * @param requestedMbid the ID the record was asked for by, which is the one we hold
     */
    VenueRecord venue(String requestedMbid, String json) {
        JsonNode venue = mapper.readTree(json);
        List<RecordingLink> recordings = new ArrayList<>();
        List<ReleaseLink> releases = new ArrayList<>();
        List<EventLink> events = new ArrayList<>();
        for (JsonNode relation : venue.path("relations")) {
            switch (relation.path("type").asString("")) {
                case "recorded at" -> {
                    if (relation.path("attributes").isEmpty()) {
                        addRecording(recordings, relation);
                        addRelease(releases, relation);
                    }
                }
                case "held at" -> addEvent(events, relation.path("event"));
                default -> { }
            }
        }
        JsonNode lifeSpan = venue.path("life-span");
        String endedOn = textOrNull(lifeSpan.path("end"));
        return new VenueRecord(requestedMbid, lifeSpan.path("ended").asBoolean(false),
                MomentDate.isReadable(endedOn) ? endedOn : null, recordings, releases, events);
    }

    /** @param requestedMbid the ID the record was asked for by, which is the one the venue links to */
    ReleaseRecord release(String requestedMbid, String json) {
        JsonNode release = mapper.readTree(json);
        JsonNode artists = release.path("artist-credit");
        Credit credit = credit(artists);
        boolean severalPlaces = recordingPlaces(release).size() > 1;
        // With several artists and several places, any one of them may have played only elsewhere.
        boolean performerKnown = credit != null && !(severalPlaces && artists.size() > 1);
        return new ReleaseRecord(requestedMbid, textOrNull(release.path("title")),
                textOrNull(release.path("status")), credit,
                performerKnown ? performer(credit.text(), artists, recordingArtists(release)) : null, severalPlaces);
    }

    private static void addRecording(List<RecordingLink> recordings, JsonNode relation) {
        JsonNode recording = relation.path("recording");
        if (recording.isObject()) {
            recordings.add(new RecordingLink(textOrNull(relation.path("begin")), textOrNull(relation.path("end")),
                    credit(recording.path("artist-credit"))));
        }
    }

    private static void addRelease(List<ReleaseLink> releases, JsonNode relation) {
        String mbid = textOrNull(relation.path("release").path("id"));
        String title = textOrNull(relation.path("release").path("title"));
        if (mbid != null && title != null) {
            releases.add(new ReleaseLink(mbid, title, textOrNull(relation.path("begin")),
                    textOrNull(relation.path("end"))));
        }
    }

    /** An event carries its own dates. Its relation to the venue had none in any reply we looked at. */
    private static void addEvent(List<EventLink> events, JsonNode event) {
        String mbid = textOrNull(event.path("id"));
        String title = textOrNull(event.path("name"));
        if (mbid != null && title != null) {
            JsonNode lifeSpan = event.path("life-span");
            events.add(new EventLink(mbid, title, textOrNull(lifeSpan.path("begin")),
                    textOrNull(lifeSpan.path("end")), event.path("cancelled").asBoolean(false)));
        }
    }

    /**
     * The credit as MusicBrainz writes it, which can differ from the artists' own names.
     *
     * @return null if a name, the first artist's ID or a phrase between two names is missing: the text would
     *     then name the wrong people
     */
    private static Credit credit(JsonNode parts) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            String name = textOrNull(parts.path(i).path("name"));
            JsonNode joinPhrase = parts.path(i).path("joinphrase");
            boolean last = i == parts.size() - 1;
            if (name == null || (!last && !joinPhrase.isString())) {
                return null;
            }
            text.append(name).append(joinPhrase.asString(""));
        }
        String mbid = textOrNull(parts.path(0).path("artist").path("id"));
        return mbid == null ? null : new Credit(text.toString().strip(), artistName(parts.path(0)), mbid);
    }

    /** The IDs of all artists credited on the release's recordings. A track's own credit can name the composer. */
    private static Set<String> recordingArtists(JsonNode release) {
        Set<String> mbids = new HashSet<>();
        for (JsonNode medium : release.path("media")) {
            for (JsonNode track : medium.path("tracks")) {
                for (JsonNode part : track.path("recording").path("artist-credit")) {
                    mbids.add(part.path("artist").path("id").asString(""));
                }
            }
        }
        return mbids;
    }

    /**
     * The IDs of all places the release was recorded at, even if only a part was: "additional" recordings made
     * elsewhere still mean that not all of it was made here. Mixing and mastering do not count.
     */
    private static Set<String> recordingPlaces(JsonNode release) {
        Set<String> mbids = new HashSet<>();
        for (JsonNode relation : release.path("relations")) {
            if ("place".equals(relation.path("target-type").asString(""))
                    && "recorded at".equals(relation.path("type").asString(""))) {
                mbids.add(relation.path("place").path("id").asString(""));
            }
        }
        return mbids;
    }

    /** @return the first real artist of the credit who is on a recording, with the whole credit's text; or null */
    private static Credit performer(String creditText, JsonNode parts, Set<String> recordingArtists) {
        for (JsonNode part : parts) {
            String mbid = textOrNull(part.path("artist").path("id"));
            String name = artistName(part);
            if (mbid != null && recordingArtists.contains(mbid) && !Credit.isPlaceholderName(name)) {
                return new Credit(creditText, name, mbid);
            }
        }
        return null;
    }

    /**
     * The name as credited, except for a placeholder. "Various Artists" can be credited as "Various", which
     * would pass for a real artist, so there the placeholder's own name is kept.
     */
    private static String artistName(JsonNode part) {
        String ownName = textOrNull(part.path("artist").path("name"));
        return ownName != null && Credit.isPlaceholderName(ownName) ? ownName : part.path("name").asString();
    }

    private static String textOrNull(JsonNode node) {
        return node.isString() && !node.asString().isBlank() ? node.asString() : null;
    }
}
