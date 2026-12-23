package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.music.VenueRecord.EventLink;
import com.curiosityengine.pipeline.music.VenueRecord.RecordingLink;
import com.curiosityengine.pipeline.music.VenueRecord.ReleaseLink;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** The files are real replies from MusicBrainz (CC0), cut down to a few relations or tracks. */
class VenueParserTest {

    private static final String PENTHOUSE = "a354a63c-0be3-4ae1-aa3c-58bf7ba7e1d1";
    private static final String NEUMOS = "2708031b-b930-4876-8bbb-bfdf5e2e8ec1";
    private static final String COLTRANE = "b625448e-bf4a-41c3-a421-72ad46cdb831";

    private final VenueParser parser = new VenueParser(JsonMapper.builder().build());

    @Test
    void readsAClosedVenueWithItsRecordingsAndReleases() {
        VenueRecord venue = parser.venue(PENTHOUSE, fixture("venue-penthouse.json"));

        assertThat(venue.mbid()).isEqualTo(PENTHOUSE);
        assertThat(venue.ended()).isTrue();
        assertThat(venue.endedOn()).isEqualTo("1968");
        assertThat(venue.releases()).containsExactly(new ReleaseLink("8e9ef77f-414c-4121-b926-b74684977609",
                "A Love Supreme: Live in Seattle", "1965-10-02", "1965-10-02"));
        assertThat(venue.recordings()).hasSize(11)
                .contains(
                        new RecordingLink("1962-02-07", "1962-10-31", new Credit("Ernestine Anderson",
                                "Ernestine Anderson", "d4fed395-5b9d-4b70-b45a-c6cbb0b46c9e")),
                        new RecordingLink("1965-09-30", "1965-09-30",
                                new Credit("John Coltrane feat. Pharoah Sanders", "John Coltrane", COLTRANE)));
        assertThat(venue.events()).isEmpty();
    }

    /** MusicBrainz calls the artist "The Wynton Kelly Trio", but this recording does not. */
    @Test
    void creditUsesTheNamesAsCredited() {
        assertThat(parser.venue(PENTHOUSE, fixture("venue-penthouse.json")).recordings())
                .contains(new RecordingLink("1996-04", null, new Credit("Wynton Kelly Trio & Wes Montgomery",
                        "Wynton Kelly Trio", "8218b061-2d51-4375-affd-2e272083d12a")));
    }

    @Test
    void eventDatesComeFromTheEventItself() {
        VenueRecord venue = parser.venue(NEUMOS, fixture("venue-neumos.json"));

        assertThat(venue.ended()).isFalse();
        assertThat(venue.endedOn()).isNull();
        assertThat(venue.events()).containsExactly(
                new EventLink("9524be97-38a3-4acd-899d-66dcd97ab6e3", "Anna von Hausswolff at Neumos, Seattle, WA",
                        "2027-01-12", "2027-01-12", false),
                new EventLink("6590d188-8315-43db-8d82-99341918a0c5", "Holy Wave at Barboza",
                        "2022-08-31", null, false),
                new EventLink("fdadd953-ef5d-4050-8149-92eba7d61055",
                        "MAKE / BREAK YOURSELF The West Coast Tour: Seattle", "2024-04-02", "2024-04-02", true),
                new EventLink("fe2012cd-43f8-4135-8a2f-fcd209e856ec", "Dinosaur Jr. at Neumos",
                        "2007-09-11", "2007-09-11", false));
    }

    @Test
    void recordingWithoutArtistCreditsHasNoCredit() {
        assertThat(parser.venue(NEUMOS, fixture("venue-neumos.json")).recordings())
                .containsExactly(new RecordingLink("2005-06-19", "2005-06-19", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "[]",
            "[{\"name\":\"Invented\",\"joinphrase\":\"\",\"artist\":null}]",
            "[{\"name\":\"Invented\",\"joinphrase\":\"\",\"artist\":{\"id\":null}}]",
            "[{\"name\":null,\"joinphrase\":\"\",\"artist\":{\"id\":\"a1\",\"name\":\"Invented\"}}]",
            "[{\"name\":\"Invented\",\"joinphrase\":\" & \",\"artist\":{\"id\":\"a1\"}},{\"artist\":{\"id\":\"a2\"}}]",
            "[{\"name\":\"Invented\",\"joinphrase\":null,\"artist\":{\"id\":\"a1\"}},{\"name\":\"Other\"}]"})
    void incompleteCreditIsNoCredit(String credit) {
        assertThat(parser.release("r1", "{\"title\":\"Invented\",\"artist-credit\":" + credit + "}").credit())
                .isNull();
    }

    @Test
    void joinPhraseMayBeMissingAfterTheLastName() {
        assertThat(credit("[{\"name\":\"Invented\",\"artist\":{\"id\":\"a1\"}}]"))
                .isEqualTo(new Credit("Invented", "Invented", "a1"));
    }

    /** MusicBrainz's stand-in artists can be credited under another name, as any artist can. */
    @Test
    void placeholderIsRecognizedWhateverItIsCreditedAs() {
        assertThat(credit("[{\"name\":\"Various\",\"joinphrase\":\"\","
                + "\"artist\":{\"id\":\"a1\",\"name\":\"Various Artists\"}}]").isPlaceholder()).isTrue();
        assertThat(credit("[{\"name\":\"Unknown Artist\",\"joinphrase\":\"\","
                + "\"artist\":{\"id\":\"a1\",\"name\":\"[unknown]\"}}]").isPlaceholder()).isTrue();
        assertThat(credit("[{\"name\":\"[unknown]\",\"joinphrase\":\"\","
                + "\"artist\":{\"id\":\"a1\",\"name\":\"Invented\"}}]").isPlaceholder()).isTrue();
        assertThat(credit("[{\"name\":\"Invented\",\"joinphrase\":\"\","
                + "\"artist\":{\"id\":\"a1\",\"name\":\"Invented Trio\"}}]").isPlaceholder()).isFalse();
    }

    @Test
    void onlyRecordedAtAndHeldAtAreRead() {
        VenueRecord venue = parser.venue("v1", """
                {"id":"v1","relations":[
                  {"type":"mixed at","recording":{"id":"x1","title":"Invented"}},
                  {"type":"mastered at","release":{"id":"x2","title":"Invented"}},
                  {"type":"recorded at","release":{"id":"r1","title":"Invented"},"begin":"1970","end":null},
                  {"type":"held at","event":{"id":"e1","name":"Invented"}}]}""");

        assertThat(venue.recordings()).isEmpty();
        assertThat(venue.releases()).containsExactly(new ReleaseLink("r1", "Invented", "1970", null));
        assertThat(venue.events()).containsExactly(new EventLink("e1", "Invented", null, null, false));
    }

    /** Only a part of these was made here, so "recorded here" would claim too much. */
    @Test
    void partialLinkIsIgnored() {
        VenueRecord venue = parser.venue("v1", """
                {"id":"v1","relations":[
                  {"type":"recorded at","attributes":["additional"],"recording":{"id":"x1","title":"Invented"}},
                  {"type":"recorded at","attributes":["spoken vocals"],"release":{"id":"r1","title":"Invented"}},
                  {"type":"recorded at","attributes":[],"recording":{"id":"x2","title":"Invented"},"begin":"1970"},
                  {"type":"recorded at","attributes":[],"release":{"id":"r2","title":"Invented"}}]}""");

        assertThat(venue.recordings()).containsExactly(new RecordingLink("1970", null, null));
        assertThat(venue.releases()).containsExactly(new ReleaseLink("r2", "Invented", null, null));
    }

    @Test
    void releaseOrEventWithoutAnIdOrTitleIsLeftOut() {
        VenueRecord venue = parser.venue("v1", """
                {"id":"v1","relations":[
                  {"type":"recorded at","release":{"id":null,"title":"Invented"}},
                  {"type":"recorded at","release":{"id":"r1","title":""}},
                  {"type":"held at","event":{"name":"Invented"}},
                  {"type":"held at","event":{"id":"e1","name":null}},
                  {"type":"held at","event":null}]}""");

        assertThat(venue.releases()).isEmpty();
        assertThat(venue.events()).isEmpty();
    }

    @Test
    void venueKeepsTheRequestedIdAndOnlyAReadableClosingDate() {
        VenueRecord venue = parser.venue("asked", "{\"id\":\"merged\",\"life-span\":{\"ended\":true,\"end\":\"\"}}");

        assertThat(venue.mbid()).isEqualTo("asked");
        assertThat(venue.ended()).isTrue();
        assertThat(venue.endedOn()).isNull();
        assertThat(venue.recordings()).isEmpty();
        assertThat(parser.venue("v1", "{\"id\":\"v1\"}").ended()).isFalse();
    }

    @Test
    void readsARelease() {
        assertThat(parser.release("asked", """
                {"id":"merged","title":"Invented","status":"Official","artist-credit":[
                  {"name":"First","joinphrase":" & ","artist":{"id":"a1","name":"First"}},
                  {"name":"Second","joinphrase":"","artist":{"id":"a2","name":"Second"}}]}"""))
                .isEqualTo(new ReleaseRecord("asked", "Invented", "Official",
                        new Credit("First & Second", "First", "a1"), null, false));
        assertThat(parser.release("r1", "{\"id\":\"r1\",\"status\":null}"))
                .isEqualTo(new ReleaseRecord("r1", null, null, null, null, false));
    }

    /** The first track itself is credited to a composer, but its recording is not. */
    @Test
    void trackCreditDoesNotMakeAPerformer() {
        ReleaseRecord release = parser.release("r1", fixture("release-klezmer.json"));

        assertThat(release.credit()).isEqualTo(new Credit("Schoenfield, Starer, Golijov, Weinberg", "Schoenfield",
                "bba4f5c9-9942-4347-bb97-02a221a4adbd"));
        assertThat(release.performer()).isNull();
    }

    /** What this release's data cannot tell us: MusicBrainz credits its recordings to the composer as well. */
    @Test
    void composerCreditedOnTheRecordingsPassesForAPerformer() {
        ReleaseRecord release = parser.release("r1", fixture("release-winter.json"));

        assertThat(release.performer()).isEqualTo(release.credit());
        assertThat(release.performer().artistMbid()).isEqualTo("9ddd7abc-9e1b-471d-8031-583bc6bc8be9");
    }

    /** A placeholder never counts as an artist, not even behind a real one. */
    @Test
    void placeholderIsNoPerformer() {
        assertThat(parser.release("r1", """
                {"title":"Invented","artist-credit":[
                   {"name":"Composer","joinphrase":"; ","artist":{"id":"a1","name":"Composer"}},
                   {"name":"Unknown Artist","joinphrase":"","artist":{"id":"a2","name":"[unknown]"}}],
                 "media":[{"tracks":[{"recording":{"artist-credit":[{"name":"[unknown]","artist":{"id":"a2"}}]}}]}]}""")
                .performer()).isNull();
    }

    /** Any field can be missing, and a release can have several discs. */
    @Test
    void performerIsFoundAmongIncompleteRecordings() {
        assertThat(parser.release("r1", """
                {"title":"Invented","artist-credit":[{"name":"Invented","artist":{"id":"a1"}}],
                 "media":[null,{"tracks":null},{"tracks":[null,{"recording":null},{"recording":{"artist-credit":null}},
                   {"recording":{"artist-credit":[{"artist":null},{"artist":{"id":null}}]}}]},
                   {"tracks":[{"recording":{"artist-credit":[{"artist":{"id":"a1"}}]}}]}]}""").performer())
                .isEqualTo(new Credit("Invented", "Invented", "a1"));
    }

    @Test
    void severalPlacesAreCountedOnceEachWhateverTheirAttributes() {
        String here = """
                {"type":"recorded at","target-type":"place","attributes":[],"place":{"id":"p1"}}""";
        String hereAgain = here.replace("[]", "[],\"begin\":\"1991\"");
        String partOfItElsewhere = here.replace("[]", "[\"additional\"]").replace("p1", "p2");

        assertThat(severalPlaces("")).isFalse();
        assertThat(severalPlaces(here)).isFalse();
        assertThat(severalPlaces(here + "," + hereAgain)).isFalse();
        assertThat(severalPlaces(here + "," + partOfItElsewhere)).isTrue();
        assertThat(severalPlaces(here + "," + partOfItElsewhere.replace("recorded at", "mixed at"))).isFalse();
        assertThat(severalPlaces(here + "," + partOfItElsewhere.replace("\"place\",", "\"area\","))).isFalse();
    }

    private boolean severalPlaces(String relations) {
        return parser.release("r1", "{\"id\":\"r1\",\"relations\":[" + relations + "]}").severalPlaces();
    }

    private Credit credit(String artistCredit) {
        return parser.release("r1", "{\"title\":\"Invented\",\"artist-credit\":" + artistCredit + "}").credit();
    }

    static String fixture(String name) {
        try {
            return Files.readString(Path.of("src/test/resources/musicbrainz", name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
