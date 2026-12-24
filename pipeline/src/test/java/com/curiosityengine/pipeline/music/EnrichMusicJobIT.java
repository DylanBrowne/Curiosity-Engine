package com.curiosityengine.pipeline.music;

import static com.curiosityengine.pipeline.music.FakeMusicBrainz.CLOSED_WITHOUT_A_DATE;
import static com.curiosityengine.pipeline.music.FakeMusicBrainz.OPEN;
import static com.curiosityengine.pipeline.music.FakeMusicBrainz.closed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.support.RunEndings;
import com.curiosityengine.pipeline.wikidata.FakeEntities;
import com.curiosityengine.pipeline.wikidata.FakeSparql;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * End to end: real job, real Postgres, and one fake server that plays MusicBrainz ({@link FakeMusicBrainz}) and
 * Wikidata. Everything on it is invented. Tests number their places, venues, releases and artists, and the
 * helpers at the end turn a number into an ID. The two spies do what the real beans do unless a test makes one
 * fail.
 */
@ExtendWith(OutputCaptureExtension.class)
class EnrichMusicJobIT extends PostgresTestBase {

    private static final String REGION = "it-music";
    private static final String OTHER_REGION = "it-music-other";
    private static final String SPARQL = "/sparql";
    private static final String ENTITIES = "/w/api.php";

    private static final FakeWikidataServer SERVER = new FakeWikidataServer();
    private static final FakeMusicBrainz MUSICBRAINZ = new FakeMusicBrainz(SERVER);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.regions." + REGION + ".display-name", () -> REGION);
        registry.add("curiosity.regions." + REGION + ".bounds.south", () -> "47");
        registry.add("curiosity.regions." + REGION + ".bounds.west", () -> "-123");
        registry.add("curiosity.regions." + REGION + ".bounds.north", () -> "48");
        registry.add("curiosity.regions." + REGION + ".bounds.east", () -> "-122");
        registry.add("curiosity.regions." + REGION + ".tile-degrees", () -> "1");
        registry.add("curiosity.musicbrainz.api-url", () -> SERVER.uri(FakeMusicBrainz.API).toString());
        registry.add("curiosity.musicbrainz.min-delay-ms", () -> "0");
        registry.add("curiosity.musicbrainz.max-attempts", () -> "1");
        registry.add("curiosity.wikidata.sparql-url", () -> SERVER.uri(SPARQL).toString());
        registry.add("curiosity.wikidata.api-url", () -> SERVER.uri(ENTITIES).toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
    }

    @AfterAll
    static void stopServer() {
        SERVER.close();
    }

    @MockitoSpyBean PipelineRunRepository runs;
    @MockitoSpyBean QualityCheckRepository qualityChecks;
    @Autowired EnrichMusicJob job;
    @Autowired JdbcClient jdbc;

    /** Wikidata's side: rows of the artist query by MusicBrainz ID, and entities and revisions by QID. */
    private final Map<String, String> artistRows = new ConcurrentHashMap<>();
    private final Map<String, String> entities = new ConcurrentHashMap<>();
    private final Map<String, Long> revisions = new ConcurrentHashMap<>();

    private StagingFixtures staging;
    private long fixtureRun;
    private int requestsBefore;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        // The raw tables are only ever added to, so forget what earlier tests of this class stored.
        jdbc.sql("delete from raw.musicbrainz_venue where key like '88880000-%'").update();
        jdbc.sql("delete from raw.musicbrainz_release where key like '88880000-%'").update();
        jdbc.sql("delete from raw.wikidata_entity where qid like 'Q881__'").update();
        fixtureRun = runs.start("enrich-music-it-fixture"); // stands in for the ingest that staged the places
        runs.succeed(fixtureRun);
        MUSICBRAINZ.reset();
        SERVER.on(SPARQL, this::sparql);
        SERVER.on(ENTITIES,
                request -> Response.ok(FakeEntities.entitiesResponse(request.query().get("ids"), entities)));
        requestsBefore = SERVER.requests().size();
    }

    // --- a run that works ------------------------------------------------------------------------

    @Test
    void stagesMomentsArtistsAndClosingDate(CapturedOutput output) {
        seedThreePlaces();

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(result.counts()).as("3 venues and a release; raw also gets 2 artists; 3 moments and a closing date")
                .isEqualTo(new RunCounts(3, 4, 6, 0, 0, 0, 0, 2, 4));
        assertThat(moments()).containsExactly(
                "Q88001|1|release|Artist 1|Q88101|“Live” by Artist 1 was recorded here on 2 October 1965.",
                "Q88001|2|session|Artist 2|Q88102|Artist 2 recorded here on 20 June 1963.",
                "Q88002|1|event|-|-|Invented Festival (1 May 1970)");
        assertThat(rows("select artist_mbid || ' ' || source_url from staging.music_moment where kind = 'release'"))
                .containsExactly(artistId(1) + " https://musicbrainz.org/release/" + releaseId(1));
        assertThat(ends()).containsExactly("Q88001|1968-08|https://musicbrainz.org/place/" + venueId(1));
        assertThat(rows("select qid || ' ' || label from staging.topic order by qid"))
                .containsExactly("Q88101 Artist 1", "Q88102 Artist 2");
        assertThat(checks(result.runId())).containsExactly(
                "music_place_count_drop|BLOCKING|t|current=0 next=2 min=0");
        assertThat(latestRun())
                .containsEntry("id", result.runId()).containsEntry("job_name", "enrich-music")
                .containsEntry("status", "SUCCEEDED").containsEntry("error_message", null)
                .containsEntry("discovered", 3).containsEntry("fetched", 4).containsEntry("raw_inserted", 6)
                .containsEntry("skipped", 0).containsEntry("topics_staged", 2).containsEntry("enriched", 4);
        assertThat(output).contains("places with moments: 2 {RELEASE=1, SESSION=1, EVENT=1}; artists linked: 2;"
                + " venues skipped: 0; venues gone: 0");
    }

    @Test
    void unchangedRerunStoresAndChangesNothing(CapturedOutput output) {
        seedThreePlaces();
        job.run(REGION, false);
        List<String> before = stagedRows();

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts()).as("all is asked for again, and nothing is new")
                .isEqualTo(new RunCounts(3, 4, 0, 0, 0, 0, 0, 0, 0));
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(output.getOut().lines().filter(line -> line.contains("artists linked: 2")))
                .as("both runs, though the second staged no topic").hasSize(2);
    }

    @Test
    void recordsAreLookedUpOnceAndInAFixedOrder() {
        place(1, 3);
        place(2, 1, 2);
        MUSICBRAINZ.releases.put(releaseId(1), release(1));
        MUSICBRAINZ.releases.put(releaseId(2), release(2));
        venue(3, OPEN, releaseLink("1965", 2), releaseLink("1965", 1));
        venue(1, OPEN, releaseLink("1965", 2));
        venue(2, OPEN);

        job.run(REGION, false);

        assertThat(musicBrainzRequests())
                .containsExactly(venueId(1), venueId(2), venueId(3), releaseId(1), releaseId(2));
    }

    // --- records that do not come ----------------------------------------------------------------

    @Test
    void skippedVenueKeepsItsOldMoments(CapturedOutput output) {
        seedPlacesWithASession(4);
        venue(2, closed("1968"), session("1963-06-20", 2));
        job.run(REGION, false);
        venue(1, OPEN, session("1964-01-01", 1));
        MUSICBRAINZ.down.add(venueId(2));

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts()).isEqualTo(new RunCounts(4, 3, 1, 0, 0, 1, 0, 0, 1));
        assertThat(momentTexts()).containsExactly(
                "Artist 1 recorded here on 1 January 1964.", "Artist 2 recorded here on 20 June 1963.",
                "Artist 3 recorded here on 20 June 1963.", "Artist 4 recorded here on 20 June 1963.");
        assertThat(ends()).containsExactly("Q88002|1968|https://musicbrainz.org/place/" + venueId(2));
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains(venueId(2))))
                .hasSize(1);
        assertThat(output).contains("venues skipped: 1; venues gone: 0");
    }

    @Test
    void goneVenueLosesItsMoments(CapturedOutput output) {
        seedPlacesWithASession(5);
        venue(2, closed("1968"), session("1963-06-20", 2));
        job.run(REGION, false);
        MUSICBRAINZ.venues.remove(venueId(2));

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts()).as("a 404 is an answer; a moment and a closing date are deleted")
                .isEqualTo(new RunCounts(5, 5, 0, 0, 0, 0, 0, 0, 2));
        assertThat(rows("select qid from staging.music_moment order by qid"))
                .containsExactly("Q88001", "Q88003", "Q88004", "Q88005");
        assertThat(ends()).isEmpty();
        assertThat(output).contains("venues skipped: 0; venues gone: 1");
    }

    @Test
    void failedReleaseLookupDropsOnlyThatRelease(CapturedOutput output) {
        place(1, 1);
        IntStream.rangeClosed(1, 4).forEach(i -> MUSICBRAINZ.releases.put(releaseId(i), release(i)));
        venue(1, OPEN, releaseLink("1961", 1), releaseLink("1962", 2), releaseLink("1963", 3), releaseLink("1964", 4));
        MUSICBRAINZ.down.add(releaseId(1)); // the earliest, so it would come first

        EnrichResult result = job.run(REGION, false);

        assertThat(result.counts()).isEqualTo(new RunCounts(1, 4, 4, 0, 0, 1, 0, 0, 3));
        assertThat(momentTexts()).containsExactly(
                "“Release 2” by Artist 2 was recorded here in 1962.",
                "“Release 3” by Artist 3 was recorded here in 1963.",
                "“Release 4” by Artist 4 was recorded here in 1964.");
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains(releaseId(1))))
                .hasSize(1);
        assertThat(output).as("the release is not counted as a venue").contains("venues skipped: 0");
    }

    @Test
    void skippedReleaseUsesItsStoredRecordAndAGoneOneDoesNot(CapturedOutput output) {
        place(1, 1);
        IntStream.rangeClosed(1, 4).forEach(i -> MUSICBRAINZ.releases.put(releaseId(i), release(i)));
        venue(1, OPEN, releaseLink("1961", 1), releaseLink("1962", 2), releaseLink("1963", 3), releaseLink("1964", 4));
        job.run(REGION, false);
        MUSICBRAINZ.down.add(releaseId(1));
        MUSICBRAINZ.releases.remove(releaseId(2));

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts().skipped()).isEqualTo(1);
        assertThat(momentTexts()).containsExactly(
                "“Release 1” by Artist 1 was recorded here in 1961.",
                "“Release 3” by Artist 3 was recorded here in 1963.",
                "“Release 4” by Artist 4 was recorded here in 1964.");
        assertThat(output).contains("venues skipped: 0; venues gone: 0; releases skipped: 1");
    }

    @Test
    void stopsEarlyWhenTooManyVenuesFail() {
        seedPlacesWithASession(8);
        MUSICBRAINZ.down.addAll(List.of(venueId(2), venueId(4)));
        assertThat(job.run(REGION, false).written()).as("two of eight are 25%, which is allowed").isTrue();
        List<String> before = stagedRows();
        assertThat(before).hasSize(6);
        MUSICBRAINZ.down.add(venueId(5));
        requestsBefore = SERVER.requests().size();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("3 of 8").hasMessageContaining("venue")
                .hasCauseInstanceOf(UpstreamException.class);

        assertThat(musicBrainzRequests()).as("nothing is asked after the third failure")
                .containsExactly(venueId(1), venueId(2), venueId(3), venueId(4), venueId(5));
        assertThat(newRequests()).hasSize(5);
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 8)
                .containsEntry("fetched", 2).containsEntry("skipped", 3).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains("3 of 8");
    }

    @Test
    void stopsEarlyWhenTooManyReleasesFail() {
        place(1, 1);
        IntStream.rangeClosed(1, 8).forEach(i -> MUSICBRAINZ.releases.put(releaseId(i), release(i)));
        venue(1, OPEN, IntStream.rangeClosed(1, 8).mapToObj(i -> releaseLink("196" + i, i)).toArray(String[]::new));
        MUSICBRAINZ.down.addAll(List.of(releaseId(2), releaseId(4)));
        assertThat(job.run(REGION, false).written()).as("two of eight are 25%, which is allowed").isTrue();
        List<String> before = stagedRows();
        assertThat(before).hasSize(3);
        MUSICBRAINZ.down.add(releaseId(5));
        requestsBefore = SERVER.requests().size();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("3 of 8").hasMessageContaining("release")
                .hasCauseInstanceOf(UpstreamException.class);

        assertThat(musicBrainzRequests()).as("nothing is asked after the third failure").containsExactly(
                venueId(1), releaseId(1), releaseId(2), releaseId(3), releaseId(4), releaseId(5));
        assertThat(newRequests()).hasSize(6);
        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("fetched", 3)
                .containsEntry("skipped", 3).containsEntry("enriched", 0);
    }

    // --- closing dates ---------------------------------------------------------------------------

    @Test
    void placeWithOneOpenVenueHasNoClosingDate() {
        place(1, 1, 2);
        venue(1, closed("1968"));
        venue(2, OPEN);
        place(2, 3);
        venue(3, CLOSED_WITHOUT_A_DATE);

        job.run(REGION, false);

        assertThat(ends()).isEmpty();
    }

    @Test
    void latestClosingDateOfAPlaceWins() {
        place(1, 1, 2, 3);
        venue(1, closed("1968-08"));
        venue(2, closed("1970"));
        venue(3, closed("1969-12-31"));
        place(2, 4, 5);
        venue(4, CLOSED_WITHOUT_A_DATE);
        venue(5, closed("1980"));

        job.run(REGION, false);

        assertThat(ends()).containsExactly("Q88001|1970|https://musicbrainz.org/place/" + venueId(2),
                "Q88002|1980|https://musicbrainz.org/place/" + venueId(5));
    }

    @Test
    void unknownVenueLeavesNoClosingDateButAGoneOneDoesNotCount() {
        place(1, 1, 2);
        venue(1, closed("1968"));
        MUSICBRAINZ.down.add(venueId(2)); // never stored, so it may be open
        place(2, 3, 4);
        venue(3, closed("1970")); // venue 4 has no record

        job.run(REGION, false);

        assertThat(ends()).containsExactly("Q88002|1970|https://musicbrainz.org/place/" + venueId(3));
    }

    // --- artists ---------------------------------------------------------------------------------

    @Test
    void artistWithoutAnItemStaysText() {
        place(1, 1);
        venue(1, OPEN, session("1963-06-20", 1));

        EnrichResult result = job.run(REGION, false);

        assertThat(moments()).containsExactly(
                "Q88001|1|session|Artist 1|-|Artist 1 recorded here on 20 June 1963.");
        assertThat(result.counts().topicsStaged()).isZero();
        assertThat(rows("select qid from staging.topic")).isEmpty();
        assertThat(SERVER.requests().stream().skip(requestsBefore).filter(r -> r.path().equals(ENTITIES))).isEmpty();
    }

    /** The choice needs to know every artist, but only those chosen belong in the graph. */
    @Test
    void allArtistsAreRankedButOnlyChosenOnesAreStaged() {
        place(1, 1);
        venue(1, OPEN, session("1961-01-01", 1), session("1962-01-01", 2), session("1963-01-01", 3),
                session("1964-01-01", 4), session("1965-01-01", 5));
        artist(1, 500, "1893-11-06T00:00:00Z"); // had died, so was never here
        artist(2, 1, null);
        artist(3, 10, null);
        artist(4, 20, null);
        artist(5, 100, null);

        job.run(REGION, false);

        assertThat(rows("select artist_qid from staging.music_moment order by position"))
                .containsExactly("Q88105", "Q88104", "Q88103");
        assertThat(rows("select qid from staging.topic order by qid")).containsExactly("Q88103", "Q88104", "Q88105");
    }

    @Test
    void artistThatCannotBeStagedKeepsItsMoment(CapturedOutput output) {
        place(1, 1);
        venue(1, OPEN, session("1961-01-01", 1), session("1962-01-01", 2));
        artist(1, 10, null);
        entities.remove("Q88101"); // deleted since the Query Service last looked
        artist(2, 10, null);
        entities.put("Q88102", "{\"type\":\"item\",\"lastrevid\":7,\"id\":\"Q88102\",\"labels\":{},\"claims\":{}}");

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(result.counts()).as("one artist is rejected, for having no label; skipped counts MusicBrainz only")
                .isEqualTo(new RunCounts(1, 1, 2, 0, 1, 0, 0, 0, 2));
        assertThat(momentTexts()).containsExactly(
                "Artist 1 recorded here on 1 January 1961.", "Artist 2 recorded here on 1 January 1962.");
        assertThat(rows("select qid from staging.topic")).isEmpty();
        assertThat(rows("select qid || ' ' || reason from ops.rejected_record where run_id = " + result.runId()))
                .containsExactly("Q88102 no label");
        assertThat(output).contains("artists linked: 0");
        assertThat(output.getOut().lines()
                .filter(line -> line.contains("WARN") && line.contains("1 rejected, 1 missing")))
                .hasSize(1);
    }

    // --- a run that fails ------------------------------------------------------------------------

    /** Also what happens after an ingest from before the IDs were stored: there are places, but no IDs. */
    @Test
    void regionWithoutVenueIdsFails() {
        place(1);
        externalId(1, "P982", venueId(1)); // an area, not a venue
        place(2, 2);
        staging.retire("Q88002");
        place(3, 3);
        jdbc.sql("update staging.place set region_code = :other where qid = 'Q88003'").param("other", OTHER_REGION)
                .update();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessage("no place has a MusicBrainz ID; run ingest first");

        assertThat(latestRun()).containsEntry("job_name", "enrich-music").containsEntry("status", "FAILED")
                .containsEntry("discovered", 0);
        assertThat(errorMessage()).contains("no place has a MusicBrainz ID; run ingest first");
        assertThat(newRequests()).isEmpty();
    }

    /** With a wrong address every venue looks gone, which must not read as "every moment disappeared". */
    @Test
    void everyVenueGoneFailsEvenWithAcceptDrop() {
        seedPlacesWithASession(5);
        venue(2, closed("1968"), session("1963-06-20", 2));
        job.run(REGION, false);
        List<String> before = stagedRows();
        assertThat(before).hasSize(6);
        MUSICBRAINZ.venues.clear();

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("5 MusicBrainz venues").hasMessageContaining("curiosity.musicbrainz.api-url");

        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 5)
                .containsEntry("fetched", 5).containsEntry("skipped", 0).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains("5 MusicBrainz venues");
    }

    @Test
    void unknownRegionRecordsNoRun() {
        long lastRun = lastRunId();

        assertThatThrownBy(() -> job.run("atlantis", false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("atlantis");

        assertThat(lastRunId()).isEqualTo(lastRun);
    }

    @Test
    void wikidataOutageLeavesStagingUntouched() {
        seedThreePlaces();
        job.run(REGION, false);
        List<String> before = stagedRows();
        venue(2, OPEN, session("1971-01-01", 3));
        SERVER.on(SPARQL, request -> Response.status(503));

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(UpstreamException.class);

        assertThat(stagedRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("fetched", 4)
                .containsEntry("raw_inserted", 1).containsEntry("enriched", 0);
    }

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).hasMessageContaining("run ingest first")
                .hasSuppressedException(databaseDown);
    }

    /** Staging has been written by then, although the run log says FAILED. */
    @Test
    void runIsFailedWhenRecordingItsSuccessFails() {
        seedPlacesWithASession(1);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).succeed(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(moments()).hasSize(1);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("enriched", 1);
        assertThat(errorMessage()).isEqualTo(databaseDown.toString());
    }

    @Test
    void logsHowEachRunEnded(CapturedOutput output) {
        seedTenPlacesAndLose(3);
        Object succeeded = latestRun().get("id");

        long stopped = job.run(REGION, false).runId();

        assertThat(RunEndings.of(EnrichMusicJob.class, output)).containsExactly(
                "INFO Run " + succeeded + " succeeded: " + new RunCounts(10, 10, 10, 0, 0, 0, 0, 0, 10)
                        + ". places with moments: 10 {SESSION=10}; artists linked: 0"
                        + "; venues skipped: 0; venues gone: 0; releases skipped: 0",
                "ERROR Run " + stopped + " stopped by the drop guard, staging left unchanged: "
                        + "music_place_count_drop: 7 of 10 (70%) < 80%"
                        + ". It found places with moments: 7 {SESSION=7}; artists with a Wikidata item: 1"
                        + "; venues skipped: 0; venues gone: 3; releases skipped: 0");
    }

    // --- drop guard ------------------------------------------------------------------------------

    @Test
    void exactly80PercentIsWritten() {
        seedTenPlacesAndLose(2);

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly(
                "music_place_count_drop|BLOCKING|t|current=10 next=8 min=8");
        assertThat(moments()).hasSize(8);
    }

    @Test
    void below80PercentIsNotWritten(CapturedOutput output) {
        List<String> before = seedTenPlacesAndLose(3);

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isFalse();
        assertThat(result.checks()).extracting(c -> c.name() + " " + c.passed())
                .containsExactly("music_place_count_drop false");
        assertThat(stagedRows()).as("not even the new artist's topic").isEqualTo(before);
        assertThat(checks(result.runId())).containsExactly(
                "music_place_count_drop|BLOCKING|f|current=10 next=7 min=8");
        assertThat(result.counts()).as("raw is history, so it keeps the changed venue")
                .isEqualTo(new RunCounts(10, 10, 1, 0, 0, 0, 0, 0, 0));
        assertThat(latestRun()).containsEntry("id", result.runId()).containsEntry("status", "FAILED")
                .containsEntry("error_message", "music_place_count_drop: 7 of 10 (70%) < 80%")
                .containsEntry("raw_inserted", 1).containsEntry("enriched", 0);
        assertThat(output.getOut().lines().filter(line -> line.contains("stopped by the drop guard")))
                .as("no artist was staged").singleElement().asString()
                .contains("artists with a Wikidata item: 1").doesNotContain("linked");
    }

    @Test
    void acceptDropWritesFewerPlaces() {
        seedTenPlacesAndLose(3);

        EnrichResult result = job.run(REGION, true);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly(
                "music_place_count_drop|BLOCKING|t|current=10 next=7 min=8; overridden by --accept-drop");
        assertThat(moments()).hasSize(7).last().asString().contains("Artist 11");
        assertThat(rows("select qid from staging.topic")).containsExactly("Q88111");
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("error_message", null);
    }

    @Test
    void guardMessageStaysFirstWhenRecordingTheCheckFails() {
        List<String> before = seedTenPlacesAndLose(3);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(errorMessage()).isEqualTo("music_place_count_drop: 7 of 10 (70%) < 80%; then " + databaseDown);
        assertThat(stagedRows()).isEqualTo(before);
    }

    @Test
    void guardMessageStaysFirstWhenMarkingTheRunFailedFailsOnce() {
        List<String> before = seedTenPlacesAndLose(3);
        RuntimeException blip = new DataAccessResourceFailureException("blip");
        doThrow(blip).doCallRealMethod().when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(blip);

        assertThat(latestRun()).containsEntry("status", "FAILED");
        assertThat(errorMessage()).isEqualTo("music_place_count_drop: 7 of 10 (70%) < 80%; then " + blip);
        assertThat(stagedRows()).isEqualTo(before);
    }

    // --- scenario --------------------------------------------------------------------------------

    /** A closed venue with a release, a session and an event; a venue with only an event; and one with nothing. */
    private void seedThreePlaces() {
        place(1, 1);
        venue(1, closed("1968-08"), FakeMusicBrainz.releaseLink("1965-10-02", releaseId(1), "Live"),
                session("1963-06-20", 2), event("1964-01-01"));
        MUSICBRAINZ.releases.put(releaseId(1),
                FakeMusicBrainz.release(releaseId(1), "Live", artistId(1), "Artist 1"));
        place(2, 2);
        venue(2, OPEN, event("1970-05-01"), session("2999-01-01", 3)); // the session is still to come
        place(3, 3);
        venue(3, OPEN);
        artist(1, 250, "1967-07-17T00:00:00Z");
        artist(2, 40, null);
    }

    /** Places 1 to {@code count}, each with an open venue and a session of the artist with the same number. */
    private void seedPlacesWithASession(int count) {
        IntStream.rangeClosed(1, count).forEach(i -> {
            place(i, i);
            venue(i, OPEN, session("1963-06-20", i));
        });
    }

    /**
     * A successful run with ten places, after which MusicBrainz no longer has the first {@code lost} venues. The
     * tenth has a session of an artist who has an item, which would show in staging if the run wrote it.
     *
     * @return the staging rows of the successful run
     */
    private List<String> seedTenPlacesAndLose(int lost) {
        seedPlacesWithASession(10);
        assertThat(job.run(REGION, false).written()).isTrue();
        assertThat(moments()).hasSize(10);
        IntStream.rangeClosed(1, lost).forEach(i -> MUSICBRAINZ.venues.remove(venueId(i)));
        venue(10, OPEN, session("1963-06-20", 11));
        artist(11, 10, null);
        return stagedRows();
    }

    private void place(int number, int... venues) {
        staging.place(placeQid(number), 47.6, -122.3, fixtureRun);
        jdbc.sql("update staging.place set region_code = :region where qid = :qid")
                .param("region", REGION).param("qid", placeQid(number)).update();
        for (int venue : venues) {
            externalId(number, "P1004", venueId(venue));
        }
    }

    private void externalId(int place, String property, String value) {
        jdbc.sql("insert into staging.place_external_id (qid, property, value) values (:q, :p, :v)")
                .param("q", placeQid(place)).param("p", property).param("v", value).update();
    }

    private static void venue(int number, String lifeSpan, String... relations) {
        MUSICBRAINZ.venues.put(venueId(number), FakeMusicBrainz.venue(venueId(number), lifeSpan, relations));
    }

    private static String session(String date, int artist) {
        return FakeMusicBrainz.recording(date, artistId(artist), "Artist " + artist);
    }

    private static String event(String date) {
        return FakeMusicBrainz.event(date, id(4, 1), "Invented Festival");
    }

    private static String releaseLink(String date, int release) {
        return FakeMusicBrainz.releaseLink(date, releaseId(release), "Release " + release);
    }

    /** "Release 3" by "Artist 3". */
    private static String release(int number) {
        return FakeMusicBrainz.release(releaseId(number), "Release " + number, artistId(number), "Artist " + number);
    }

    /** Gives the artist a Wikidata item. */
    private void artist(int number, int sitelinks, String died) {
        String qid = "Q" + (88100 + number);
        artistRows.put(artistId(number),
                FakeSparql.artistRow(qid, artistId(number), Integer.toString(sitelinks), died));
        entities.put(qid, FakeEntities.topic(qid, "Artist " + number, 7));
        revisions.put(qid, 7L);
    }

    private Response sparql(Request request) {
        String query = request.query().get("query");
        if (query.contains("wdt:P434")) {
            return Response.ok(FakeSparql.artistRows(artistRows.entrySet().stream()
                    .filter(row -> query.contains(row.getKey())).map(Map.Entry::getValue).toArray(String[]::new)));
        }
        return FakeSparql.handler(() -> "", () -> revisions).apply(request);
    }

    private static String placeQid(int number) {
        return "Q" + (88000 + number);
    }

    private static String venueId(int number) {
        return id(1, number);
    }

    private static String releaseId(int number) {
        return id(2, number);
    }

    private static String artistId(int number) {
        return id(3, number);
    }

    private static String id(int kind, int number) {
        return "88880000-0000-0000-%04d-%012d".formatted(kind, number);
    }

    // --- assertion helpers -----------------------------------------------------------------------

    private List<Request> newRequests() {
        return SERVER.requests().stream().skip(requestsBefore).toList();
    }

    /** The IDs asked of MusicBrainz, in order. */
    private List<String> musicBrainzRequests() {
        return newRequests().stream().map(Request::path).filter(path -> path.startsWith(FakeMusicBrainz.API))
                .map(path -> path.substring(path.lastIndexOf('/') + 1)).toList();
    }

    private List<String> moments() {
        return rows("""
                select concat_ws('|', qid, position, kind, coalesce(artist_name, '-'), coalesce(artist_qid, '-'), text)
                from staging.music_moment order by qid, position""");
    }

    private List<String> momentTexts() {
        return rows("select text from staging.music_moment order by qid, position");
    }

    private List<String> ends() {
        return rows("select concat_ws('|', qid, ended_on, source_url) from staging.venue_end order by qid");
    }

    /** All rows this job stages with every column, so equal lists mean that nothing was written. */
    private List<String> stagedRows() {
        return Stream.of("staging.music_moment", "staging.venue_end", "staging.topic")
                .flatMap(table -> rows("select t::text from " + table + " t order by 1").stream()).toList();
    }

    private List<String> checks(long runId) {
        return jdbc.sql("""
                select concat_ws('|', check_name, severity, passed, detail) from ops.quality_check_result
                where run_id = :run""").param("run", runId).query(String.class).list();
    }

    private Map<String, Object> latestRun() {
        return jdbc.sql("select * from ops.pipeline_runs where region_code = :region order by id desc limit 1")
                .param("region", REGION).query().singleRow();
    }

    private String errorMessage() {
        return (String) latestRun().get("error_message");
    }

    private long lastRunId() {
        return jdbc.sql("select last_value from ops.pipeline_runs_id_seq").query(Long.class).single();
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
