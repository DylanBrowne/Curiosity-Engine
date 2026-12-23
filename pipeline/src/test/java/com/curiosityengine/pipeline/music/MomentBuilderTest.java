package com.curiosityengine.pipeline.music;

import static com.curiosityengine.pipeline.music.MomentKind.EVENT;
import static com.curiosityengine.pipeline.music.MomentKind.RELEASE;
import static com.curiosityengine.pipeline.music.MomentKind.SESSION;
import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.music.VenueRecord.EventLink;
import com.curiosityengine.pipeline.music.VenueRecord.RecordingLink;
import com.curiosityengine.pipeline.music.VenueRecord.ReleaseLink;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class MomentBuilderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final Credit JAMAL = new Credit("Ahmad Jamal", "Ahmad Jamal", "artist-jamal");
    private static final Credit EVANS = new Credit("The Bill Evans Trio", "The Bill Evans Trio", "artist-evans");
    private static final ReleaseRecord LIVE = new ReleaseRecord("r1", "Invented Live", "Official", JAMAL, JAMAL, false);
    private static final Credit UNKNOWN = new Credit("[unknown]", "[unknown]", "artist-unknown");
    private static final Credit VARIOUS = new Credit("Various Artists", "Various Artists", "artist-various");

    private final MomentBuilder builder = new MomentBuilder();
    private final VenueParser parser = new VenueParser(JsonMapper.builder().build());

    // Sessions

    @Test
    void groupsRecordingsByDateAndFirstArtist() {
        VenueRecord venue = recordings("v1", null,
                recording("1963-06-20", JAMAL), recording("1963-06-20", JAMAL),
                recording("1964-03-26", JAMAL), recording("1963-06-20", EVANS));

        assertThat(sessions(venue)).containsExactlyInAnyOrder(
                "Ahmad Jamal recorded here on 20 June 1963.",
                "Ahmad Jamal recorded here on 26 March 1964.",
                "The Bill Evans Trio recorded here on 20 June 1963.");
        assertThat(candidates(venue)).allSatisfy(moment -> {
            assertThat(moment.kind()).isEqualTo(SESSION);
            assertThat(moment.title()).isNull();
            assertThat(moment.sourceUrl()).isEqualTo("https://musicbrainz.org/place/v1");
            assertThat(moment.stableId()).isEqualTo(moment.credit().artistMbid());
        });
    }

    /** Two ranges in one year read the same, so they must not become two equal sentences. */
    @Test
    void differentRangesOfOneYearAreOneSession() {
        assertThat(sessions(recordings("v1", null,
                new RecordingLink("1962-02-07", "1962-10-31", JAMAL), recording("1962", JAMAL))))
                .containsExactly("Ahmad Jamal recorded here in 1962.");
    }

    @Test
    void twoIdsOfOnePlaceShareASession() {
        List<Moment> moments = candidates(
                recordings("v1", null, recording("1963-06-20", JAMAL)),
                recordings("v2", null, recording("1963-06-20", JAMAL)));

        assertThat(moments).singleElement()
                .satisfies(moment -> assertThat(moment.sourceUrl()).isEqualTo("https://musicbrainz.org/place/v1"));
    }

    @Test
    void sessionTextNeverNamesARelease() {
        VenueRecord venue = new VenueRecord("v1", false, null, List.of(recording("1963-06-20", JAMAL)),
                List.of(new ReleaseLink("r1", "Invented Bootleg", "1963-06-20", null)), List.of());
        ReleaseRecord bootleg = new ReleaseRecord("r1", "Invented Bootleg", "Bootleg", JAMAL, JAMAL, false);

        assertThat(build(Map.of("r1", bootleg), venue))
                .containsExactly(new Moment(SESSION, JAMAL, null,
                        new MomentDate(1963, 1963, LocalDate.of(1963, 6, 20)),
                        "Ahmad Jamal recorded here on 20 June 1963.", "https://musicbrainz.org/place/v1",
                        "artist-jamal"));
    }

    @Test
    void jointCreditShowsEveryoneAndCountsTheFirst() {
        Credit joint = new Credit("John Coltrane feat. Pharoah Sanders", "John Coltrane", "artist-coltrane");

        assertThat(candidates(recordings("v1", null, recording("1965-09-30", joint)))).singleElement()
                .satisfies(moment -> {
                    assertThat(moment.text())
                            .isEqualTo("John Coltrane feat. Pharoah Sanders recorded here on 30 September 1965.");
                    assertThat(moment.stableId()).isEqualTo("artist-coltrane");
                });
    }

    @Test
    void mostFrequentCreditIsShownAndATieGoesByText() {
        Credit alone = new Credit("John Coltrane", "John Coltrane", "artist-coltrane");
        Credit feat = new Credit("John Coltrane feat. Pharoah Sanders", "John Coltrane", "artist-coltrane");
        Credit featuring = new Credit("John Coltrane featuring Pharoah Sanders", "John Coltrane", "artist-coltrane");

        assertThat(sessions(recordings("v1", null, recording("1965", alone), recording("1965", featuring),
                recording("1965", featuring))))
                .containsExactly("John Coltrane featuring Pharoah Sanders recorded here in 1965.");
        assertThat(sessions(recordings("v1", null, recording("1965", featuring), recording("1965", feat))))
                .containsExactly("John Coltrane feat. Pharoah Sanders recorded here in 1965.");
    }

    @Test
    void placeholderSessionIsDropped() {
        assertThat(candidates(recordings("v1", null, recording("1963", UNKNOWN), recording("1963", VARIOUS))))
                .isEmpty();
    }

    @Test
    void sessionWithoutACreditIsDropped() {
        assertThat(candidates(recordings("v1", null, recording("1963", null)))).isEmpty();
    }

    @Test
    void undatedSessionIsDropped() {
        assertThat(candidates(recordings("v1", null, recording(null, JAMAL)))).isEmpty();
    }

    // Releases

    @Test
    void onlyOfficialReleasesCount() {
        VenueRecord venue = releases("v1", null, release("r1", "1965-10-02"), release("r2", "1965-10-02"),
                release("r3", "1965-10-02"));
        Map<String, ReleaseRecord> records = Map.of(
                "r1", LIVE,
                "r2", new ReleaseRecord("r2", "Invented Bootleg", "Bootleg", JAMAL, JAMAL, false),
                "r3", new ReleaseRecord("r3", "Invented Unclear", null, JAMAL, JAMAL, false));

        assertThat(build(records, venue)).containsExactly(new Moment(RELEASE, JAMAL, "Invented Live",
                new MomentDate(1965, 1965, LocalDate.of(1965, 10, 2)),
                "“Invented Live” by Ahmad Jamal was recorded here on 2 October 1965.",
                "https://musicbrainz.org/release/r1", "artist-jamal"));
    }

    @Test
    void releaseWithoutARecordIsDropped() {
        assertThat(candidates(releases("v1", null, release("r1", "1965")))).isEmpty();
    }

    @Test
    void releaseWithoutATitleIsDropped() {
        assertThat(build(Map.of("r1", new ReleaseRecord("r1", null, "Official", JAMAL, JAMAL, false)),
                releases("v1", null, release("r1", "1965")))).isEmpty();
    }

    @Test
    void undatedReleaseHasNoPhrase() {
        assertThat(build(Map.of("r1", LIVE),
                releases("v1", null, release("r1", null)))).singleElement().satisfies(moment -> {
                    assertThat(moment.text()).isEqualTo("“Invented Live” by Ahmad Jamal was recorded here.");
                    assertThat(moment.date()).isNull();
                });
    }

    @Test
    void placeholderReleaseKeepsItsTitle() {
        VenueRecord venue = releases("v1", null, release("r1", "1965"), release("r2", null), release("r3", "1966"));
        Map<String, ReleaseRecord> records = Map.of(
                "r1", new ReleaseRecord("r1", "Invented One", "Official", VARIOUS, VARIOUS, false),
                "r2", new ReleaseRecord("r2", "Invented Two", "Official", UNKNOWN, UNKNOWN, false),
                "r3", new ReleaseRecord("r3", "Invented Three", "Official", null, null, false)); // no credit at all

        List<Moment> moments = build(records, venue);

        assertThat(moments).extracting(Moment::text).containsExactly(
                "“Invented One” was recorded here in 1965.",
                "“Invented Two” was recorded here.",
                "“Invented Three” was recorded here in 1966.");
        assertThat(moments).extracting(Moment::stableId).containsExactly("r1", "r2", "r3");
        assertThat(moments).extracting(Moment::credit).containsOnlyNulls();
    }

    /** A real release, credited to four composers. The orchestras and soloists are only on the recordings. */
    @Test
    void composerCreditIsShownButNotLinked() {
        assertThat(realRelease("release-klezmer.json")).satisfies(moment -> {
            assertThat(moment.text()).isEqualTo("“Klezmer Concertos and Encores” by Schoenfield, Starer, Golijov, "
                    + "Weinberg was recorded here in 2001.");
            assertThat(moment.credit()).isNull();
            assertThat(moment.stableId()).isEqualTo("r1");
        });
    }

    @Test
    void releaseArtistIsTheFirstCreditedPerformer() {
        ReleaseRecord release = parser.release("r1", """
                {"title":"Invented Symphony","status":"Official","artist-credit":[
                   {"name":"Composer","joinphrase":"; ","artist":{"id":"a1"}},
                   {"name":"Orchestra","joinphrase":", ","artist":{"id":"a2"}},
                   {"name":"Conductor","joinphrase":"","artist":{"id":"a3"}}],
                 "media":[{"tracks":[{"recording":{"artist-credit":[
                   {"name":"Conductor","joinphrase":", ","artist":{"id":"a3"}},
                   {"name":"Orchestra","joinphrase":"","artist":{"id":"a2"}}]}}]}]}""");

        assertThat(build(Map.of("r1", release), releases("v1", null, release("r1", "1994")))).singleElement()
                .satisfies(moment -> {
                    assertThat(moment.text()).isEqualTo(
                            "“Invented Symphony” by Composer; Orchestra, Conductor was recorded here in 1994.");
                    assertThat(moment.credit())
                            .isEqualTo(new Credit("Composer; Orchestra, Conductor", "Orchestra", "a2"));
                    assertThat(moment.stableId()).isEqualTo("a2");
                });
    }

    @Test
    void bandThatPlaysItsOwnReleaseCounts() {
        assertThat(realRelease("release-helplessness.json")).satisfies(moment -> {
            assertThat(moment.text()).isEqualTo("“Helplessness Blues” by Fleet Foxes was recorded here in 2001.");
            assertThat(moment.stableId()).isEqualTo("fa97dd36-1b82-43d7-a6e4-2adeafd59cef");
        });
    }

    /** Soundgarden made this album at three studios, and the record names them all. */
    @Test
    void releaseMadeAtSeveralPlacesSaysPartly() {
        assertThat(realRelease("release-badmotorfinger.json")).satisfies(moment -> {
            assertThat(moment.text())
                    .isEqualTo("“Badmotorfinger” by Soundgarden was partly recorded here in 2001.");
            assertThat(moment.credit().artistName()).isEqualTo("Soundgarden");
            assertThat(moment.stableId()).isEqualTo(moment.credit().artistMbid());
        });
        assertThat(build(Map.of("r1", new ReleaseRecord("r1", "Invented", "Official", VARIOUS, null, true)),
                releases("v1", null, release("r1", null))))
                .extracting(Moment::text).containsExactly("“Invented” was partly recorded here.");
    }

    @Test
    void mixedOrMasteredElsewhereIsNotPartly() {
        assertThat(realRelease("release-congregation.json").text())
                .isEqualTo("“Congregation” by The Afghan Whigs was recorded here in 2001.");
    }

    @Test
    void partlyRecordedReleaseWithSeveralArtistsHasNoArtist() {
        ReleaseRecord release = parser.release("r1", """
                {"title":"Invented Split","status":"Official","artist-credit":[
                   {"name":"First Band","joinphrase":" / ","artist":{"id":"a1"}},
                   {"name":"Second Band","joinphrase":"","artist":{"id":"a2"}}],
                 "relations":[
                   {"type":"recorded at","target-type":"place","place":{"id":"p1"}},
                   {"type":"recorded at","target-type":"place","place":{"id":"p2"}}],
                 "media":[{"tracks":[
                   {"recording":{"artist-credit":[{"name":"First Band","artist":{"id":"a1"}}]}},
                   {"recording":{"artist-credit":[{"name":"Second Band","artist":{"id":"a2"}}]}}]}]}""");

        assertThat(build(Map.of("r1", release), releases("v1", null, release("r1", "1994")))).singleElement()
                .satisfies(moment -> {
                    assertThat(moment.text()).isEqualTo(
                            "“Invented Split” by First Band / Second Band was partly recorded here in 1994.");
                    assertThat(moment.credit()).isNull();
                    assertThat(moment.stableId()).isEqualTo("r1");
                });
        assertThat(realRelease("release-klezmer-places.json").text()).isEqualTo("“Klezmer Concertos and Encores” by "
                + "Schoenfield, Starer, Golijov, Weinberg was partly recorded here in 2001.");
    }

    /** Real titles contain straight quotes, so those around the title are curly. */
    @Test
    void titleWithQuotesIsReadable() {
        ReleaseRecord release = new ReleaseRecord("r1", "\"O\" (Original Motion Picture Score)", "Official",
                JAMAL, JAMAL, false);

        assertThat(build(Map.of("r1", release), releases("v1", null, release("r1", "1965"))))
                .extracting(Moment::text)
                .containsExactly("“\"O\" (Original Motion Picture Score)” by Ahmad Jamal was recorded here in 1965.");
    }

    // Events

    @Test
    void eventShowsItsTitleAndDate() {
        VenueRecord venue = events("v1", null, event("e1", "2007-09-11", "2007-09-11", false),
                event("e2", "2008-05-01", "2008-05-03", false), event("e3", "2009-12-31", "2010-01-01", false),
                event("e4", null, null, false));

        List<Moment> moments = candidates(venue);

        assertThat(moments).extracting(Moment::text)
                .containsExactly("Event e1 (11 September 2007)", "Event e2 (2008)", "Event e3 (2009 to 2010)");
        assertThat(moments.getFirst()).isEqualTo(new Moment(EVENT, null, "Event e1",
                new MomentDate(2007, 2007, LocalDate.of(2007, 9, 11)), "Event e1 (11 September 2007)",
                "https://musicbrainz.org/event/e1", "e1"));
    }

    @Test
    void cancelledEventIsDropped() {
        assertThat(candidates(events("v1", null, event("e1", "2008-04-03", "2008-04-03", true)))).isEmpty();
    }

    // Dates that cannot be true

    @Test
    void futureDateIsDropped() {
        VenueRecord venue = new VenueRecord("v1", false, null,
                List.of(recording("2026-12-24", JAMAL), recording("2027", JAMAL)),
                List.of(release("r1", "2027-01")),
                List.of(event("e1", "2027-01-12", "2027-01-12", false)));

        assertThat(build(Map.of("r1", LIVE), venue)).isEmpty();
    }

    @Test
    void todayAndTheCurrentMonthAndYearAreNotTheFuture() {
        assertThat(candidates(events("v1", null, event("e1", "2026-12-23", null, false),
                event("e2", "2026-12", null, false), event("e3", "2026", null, false)))).hasSize(3);
    }

    @Test
    void sessionAfterTheVenueClosedIsDropped(CapturedOutput output) {
        assertThat(sessions(recordings("v1", "1968", recording("1996-04", EVANS), recording("1996-04", EVANS),
                recording("1963-06-20", JAMAL)))).containsExactly("Ahmad Jamal recorded here on 20 June 1963.");

        assertThat(output).containsOnlyOnce("The Bill Evans Trio recorded here in 1996."); // not once a recording
        assertThat(output).contains("v1").contains("1968");
    }

    @Test
    void eventAfterTheVenueClosedIsDropped(CapturedOutput output) {
        assertThat(candidates(events("v1", "2015-06-30", event("e1", "2015-07-01", null, false),
                event("e2", "2015-06-30", null, false)))).extracting(Moment::stableId).containsExactly("e2");

        assertThat(output).containsOnlyOnce("Event e1 (1 July 2015)");
    }

    @Test
    void releaseAfterTheVenueClosedIsDropped(CapturedOutput output) {
        assertThat(build(Map.of("r1", LIVE),
                releases("v1", "1968", release("r1", "1969")))).isEmpty();

        assertThat(output).containsOnlyOnce("“Invented Live” by Ahmad Jamal was recorded here in 1969.");
    }

    @Test
    void sessionInTheClosingYearIsKept() {
        assertThat(sessions(recordings("v1", "1968", recording("1968-08-23", JAMAL))))
                .containsExactly("Ahmad Jamal recorded here on 23 August 1968.");
    }

    @Test
    void venueThatEndedWithoutADateFiltersNothing() {
        VenueRecord venue = new VenueRecord("v1", true, null, List.of(recording("1996-04", JAMAL)), List.of(),
                List.of());

        assertThat(sessions(venue)).containsExactly("Ahmad Jamal recorded here in 1996.");
    }

    @Test
    void eachVenueIsCheckedAgainstItsOwnClosingDate() {
        List<Moment> moments = candidates(
                recordings("old", "2015", recording("2016-05-10", JAMAL), recording("2016-05-10", EVANS)),
                recordings("new", null, recording("2016-05-10", JAMAL)));

        assertThat(moments).singleElement().satisfies(moment -> {
            assertThat(moment.text()).isEqualTo("Ahmad Jamal recorded here on 10 May 2016.");
            assertThat(moment.sourceUrl()).isEqualTo("https://musicbrainz.org/place/new");
        });
    }

    // Everything together

    @Test
    void sameReleaseAndEventUnderTwoIdsAreOneMomentEach() {
        VenueRecord first = new VenueRecord("v1", false, null, List.of(), List.of(release("r1", "1965")),
                List.of(event("e1", "2007-09-11", null, false)));
        VenueRecord second = new VenueRecord("v2", false, null, List.of(), first.releases(), first.events());

        assertThat(build(Map.of("r1", LIVE), first, second))
                .extracting(Moment::kind).containsExactly(RELEASE, EVENT);
    }

    @Test
    void realVenueReplyInAnyOrder() {
        VenueRecord venue = parser.venue("a354a63c-0be3-4ae1-aa3c-58bf7ba7e1d1",
                VenueParserTest.fixture("venue-penthouse.json"));
        String releaseMbid = venue.releases().getFirst().mbid();
        Credit coltrane = new Credit("John Coltrane", "John Coltrane", "b625448e-bf4a-41c3-a421-72ad46cdb831");
        Map<String, ReleaseRecord> releases = Map.of(releaseMbid, new ReleaseRecord(releaseMbid,
                "A Love Supreme: Live in Seattle", "Official", coltrane, coltrane, false));

        List<Moment> moments = build(releases, venue);

        assertThat(moments).extracting(Moment::text).containsExactlyInAnyOrder(
                "“A Love Supreme: Live in Seattle” by John Coltrane was recorded here on 2 October 1965.",
                "Ernestine Anderson recorded here in 1962.",
                "Ahmad Jamal recorded here on 20 June 1963.",
                "John Coltrane recorded here on 30 September 1965.",
                "Horace Silver , Woody Shaw , Joe Henderson , Teddy Smith & Roger Humphries recorded here in 1965.",
                "Cannonball Adderley recorded here between 1966 and 1967.",
                "The Three Sounds featuring Gene Harris recorded here on 23 August 1968.");
        assertThat(moments.getFirst().kind()).isEqualTo(RELEASE);

        List<RecordingLink> reversed = venue.recordings().reversed();
        assertThat(build(releases, new VenueRecord(venue.mbid(), venue.ended(), venue.endedOn(), reversed,
                venue.releases(), venue.events()))).isEqualTo(moments);
    }

    /** The moment of a real release reply, cut down to a few tracks, with an invented ID and date. */
    private Moment realRelease(String fixture) {
        ReleaseRecord release = parser.release("r1", VenueParserTest.fixture(fixture));
        List<Moment> moments = build(Map.of("r1", release), releases("v1", null, release("r1", "2001")));
        assertThat(moments).hasSize(1);
        return moments.getFirst();
    }

    private List<String> sessions(VenueRecord... venues) {
        return candidates(venues).stream().map(Moment::text).toList();
    }

    private List<Moment> candidates(VenueRecord... venues) {
        return build(Map.of(), venues);
    }

    private List<Moment> build(Map<String, ReleaseRecord> releases, VenueRecord... venues) {
        return builder.candidates(Arrays.asList(venues), releases, TODAY);
    }

    private static VenueRecord recordings(String mbid, String endedOn, RecordingLink... recordings) {
        return new VenueRecord(mbid, endedOn != null, endedOn, List.of(recordings), List.of(), List.of());
    }

    private static VenueRecord releases(String mbid, String endedOn, ReleaseLink... releases) {
        return new VenueRecord(mbid, endedOn != null, endedOn, List.of(), List.of(releases), List.of());
    }

    private static VenueRecord events(String mbid, String endedOn, EventLink... events) {
        return new VenueRecord(mbid, endedOn != null, endedOn, List.of(), List.of(), List.of(events));
    }

    private static RecordingLink recording(String date, Credit credit) {
        return new RecordingLink(date, date, credit);
    }

    private static ReleaseLink release(String mbid, String date) {
        return new ReleaseLink(mbid, "Invented", date, date);
    }

    private static EventLink event(String mbid, String begin, String end, boolean cancelled) {
        return new EventLink(mbid, "Event " + mbid, begin, end, cancelled);
    }
}
