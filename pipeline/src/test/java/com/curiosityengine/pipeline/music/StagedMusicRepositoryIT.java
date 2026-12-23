package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedMusicRepositoryIT extends PostgresTestBase {

    private static final String REGION = "music-test";
    private static final String OTHER_REGION = "music-test-other";
    private static final VenueEnd CLOSED = new VenueEnd("1968-08", "https://musicbrainz.org/place/v1");

    @Autowired StagedMusicRepository repo;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long run1;
    private long run2;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        run1 = runs.start("enrich-music", REGION);
        run2 = runs.start("enrich-music", REGION);
    }

    @Test
    void venuesOfCurrentPlacesOnly() {
        place("Q2", REGION);
        externalId("Q2", "P1004", "bbb");
        externalId("Q2", "P1004", "aaa");
        externalId("Q2", "P982", "an-area");
        place("Q1", REGION);
        externalId("Q1", "P1004", "ccc");
        place("Q3", REGION); // has no venue
        externalId("Q3", "P3847", "12345");
        place("Q4", REGION);
        externalId("Q4", "P1004", "ddd");
        staging.retire("Q4");
        place("Q5", OTHER_REGION);
        externalId("Q5", "P1004", "eee");

        assertThat(repo.venues(REGION)).containsExactly(
                Map.entry("Q1", List.of("ccc")), Map.entry("Q2", List.of("aaa", "bbb")));
    }

    @Test
    void replaceWritesMomentsInOrder() {
        place("Q1", REGION);
        place("Q2", REGION);
        Credit joint = new Credit("John Coltrane feat. Pharoah Sanders", "John Coltrane", "mbid-coltrane");
        Moment release = new Moment(MomentKind.RELEASE, joint, "Live", MomentDate.of("1965-10-02", null).orElseThrow(),
                "“Live” by John Coltrane feat. Pharoah Sanders was recorded here on 2 October 1965.",
                "https://musicbrainz.org/release/r1", "mbid-coltrane");
        Moment undated = new Moment(MomentKind.RELEASE, null, "Compilation", null,
                "“Compilation” was recorded here.", "https://musicbrainz.org/release/r2", "r2");
        Moment session = session("jamal", "1966", "1967");
        Moment event = new Moment(MomentKind.EVENT, null, "Festival", MomentDate.of("1970", null).orElseThrow(),
                "Festival (1970)", "https://musicbrainz.org/event/e1", "e1");

        int changed = repo.replace(REGION, Map.of("Q1", List.of(release, session, undated), "Q2", List.of(event)),
                Map.of("mbid-coltrane", "Q7346"), Map.of("Q1", CLOSED), run1);

        assertThat(changed).as("four moments and one end").isEqualTo(5);
        assertThat(rows("""
                select concat_ws('|', qid, position, kind, coalesce(artist_name, '-'), coalesce(artist_mbid, '-'),
                                 coalesce(artist_qid, '-'), coalesce(title, '-'), coalesce(happened_on::text, '-'),
                                 coalesce(happened_year::text, '-'))
                from staging.music_moment order by qid, position""")).containsExactly(
                "Q1|1|release|John Coltrane|mbid-coltrane|Q7346|Live|1965-10-02|1965",
                "Q1|2|session|jamal|mbid-jamal|-|-|-|1966",
                "Q1|3|release|-|-|-|Compilation|-|-",
                "Q2|1|event|-|-|-|Festival|-|1970");
        assertThat(rows("""
                select concat_ws('|', text, source_url, license, source_run_id = %d)
                from staging.music_moment order by qid, position""".formatted(run1))).containsExactly(
                release.text() + "|https://musicbrainz.org/release/r1|CC0-1.0|t",
                "jamal recorded here between 1966 and 1967.|https://musicbrainz.org/place/v-jamal|CC0-1.0|t",
                "“Compilation” was recorded here.|https://musicbrainz.org/release/r2|CC0-1.0|t",
                "Festival (1970)|https://musicbrainz.org/event/e1|CC0-1.0|t");
        assertThat(rows("""
                select concat_ws('|', qid, ended_on, source_url, license, source_run_id = %d)
                from staging.venue_end""".formatted(run1)))
                .containsExactly("Q1|1968-08|https://musicbrainz.org/place/v1|CC0-1.0|t");
    }

    @Test
    void replaceWithTheSameDataChangesNothing() {
        place("Q1", REGION);
        // The second moment has no artist, title or day, so a comparison that fails on null would show.
        Map<String, List<Moment>> moments = Map.of("Q1", List.of(session("a", "1963-06-20", "1963-06-20"),
                new Moment(MomentKind.RELEASE, null, "Untold", null, "“Untold” was recorded here.",
                        "https://musicbrainz.org/release/r1", "r1")));
        Map<String, String> artists = Map.of("mbid-a", "Q100");
        repo.replace(REGION, moments, artists, Map.of("Q1", CLOSED), run1);
        jdbc.sql("update staging.music_moment set updated_at = now() - interval '1 day'").update();
        jdbc.sql("update staging.venue_end set updated_at = now() - interval '1 day'").update();
        List<String> before = everything();

        assertThat(repo.replace(REGION, moments, artists, Map.of("Q1", CLOSED), run2)).isZero();

        // The rows hold source_run_id and updated_at, so equal rows mean both were kept.
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void onlyWhatDiffersIsWritten() {
        place("Q1", REGION);
        Moment first = session("a", "1963", "1963");
        Moment second = session("b", "1964", "1964");
        repo.replace(REGION, Map.of("Q1", List.of(first, second)), Map.of(), Map.of("Q1", CLOSED), run1);

        // The second artist has a Wikidata item now, and the closing date is more exact.
        int changed = repo.replace(REGION, Map.of("Q1", List.of(first, second)), Map.of("mbid-b", "Q200"),
                Map.of("Q1", new VenueEnd("1968-08-23", CLOSED.sourceUrl())), run2);

        assertThat(changed).isEqualTo(2);
        assertThat(rows("""
                select concat_ws('|', position, coalesce(artist_qid, '-'), source_run_id)
                from staging.music_moment order by position""")).containsExactly("1|-|" + run1, "2|Q200|" + run2);
        assertThat(rows("select ended_on || '|' || source_run_id from staging.venue_end"))
                .containsExactly("1968-08-23|" + run2);
    }

    @Test
    void obsoleteRowsAreDeletedAndCounted() {
        place("Q1", REGION);
        place("Q2", REGION);
        place("Q3", REGION);
        Moment kept = session("a", "1963", "1963");
        repo.replace(REGION, Map.of("Q1", List.of(kept, session("b", "1964", "1964")), "Q2", List.of(kept),
                "Q3", List.of(kept)), Map.of(), Map.of("Q1", CLOSED, "Q2", CLOSED), run1);
        staging.retire("Q3");

        int changed = repo.replace(REGION, Map.of("Q1", List.of(kept)), Map.of(), Map.of("Q1", CLOSED), run2);

        assertThat(changed).as("a moment of each place, and the end of Q2").isEqualTo(4);
        assertThat(momentKeys()).containsExactly("Q1-1");
        assertThat(endKeys()).containsExactly("Q1");
    }

    @Test
    void anotherRegionIsUntouched() {
        place("Q1", REGION);
        place("Q2", OTHER_REGION);
        List<Moment> moments = List.of(session("a", "1963", "1963"));
        repo.replace(OTHER_REGION, Map.of("Q2", moments), Map.of(), Map.of("Q2", CLOSED), run1);
        repo.replace(REGION, Map.of("Q1", moments), Map.of(), Map.of("Q1", CLOSED), run1);

        assertThat(repo.replace(REGION, Map.of(), Map.of(), Map.of(), run2)).isEqualTo(2);

        assertThat(momentKeys()).containsExactly("Q2-1");
        assertThat(endKeys()).containsExactly("Q2");
    }

    @Test
    void failedReplaceLeavesStagingAsItWas() {
        place("Q1", REGION);
        place("Q2", REGION);
        Moment old = session("a", "1963", "1963");
        repo.replace(REGION, Map.of("Q1", List.of(old), "Q2", List.of(old)), Map.of(),
                Map.of("Q1", CLOSED, "Q2", CLOSED), run1);
        List<String> before = everything();

        // The end without a source is the last thing written, so by then every other write has been done.
        assertThatThrownBy(() -> repo.replace(REGION, Map.of("Q1", List.of(session("b", "1964", "1964"))),
                Map.of(), Map.of("Q1", new VenueEnd("1970", null)), run2))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("source_url");
        assertThat(everything()).isEqualTo(before);

        Moment withoutArtist = new Moment(MomentKind.SESSION, null, null, old.date(), "Someone recorded here.",
                old.sourceUrl(), "x");
        assertThatThrownBy(() -> repo.replace(REGION, Map.of("Q1", List.of(withoutArtist)), Map.of(), Map.of(), run2))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("music_moment_session_has_artist_and_year");
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void placeOutsideTheRegionIsRejected() {
        place("Q1", REGION);
        place("Q2", OTHER_REGION);
        List<Moment> moments = List.of(session("a", "1963", "1963"));
        repo.replace(REGION, Map.of("Q1", moments), Map.of(), Map.of(), run1);
        List<String> before = everything();

        assertThatThrownBy(() -> repo.replace(REGION, Map.of("Q2", moments), Map.of(), Map.of(), run2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Q2");
        assertThatThrownBy(() -> repo.replace(REGION, Map.of(), Map.of(), Map.of("Q9", CLOSED), run2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Q9");

        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void placesWithMomentsCountsCurrentPlacesOfTheRegion() {
        for (String qid : List.of("Q1", "Q2", "Q3")) {
            place(qid, REGION);
        }
        place("Q4", OTHER_REGION);
        Moment moment = session("a", "1963", "1963");
        repo.replace(REGION, Map.of("Q1", List.of(moment, session("b", "1964", "1964")), "Q2", List.of(moment)),
                Map.of(), Map.of("Q3", CLOSED), run1);
        repo.replace(OTHER_REGION, Map.of("Q4", List.of(moment)), Map.of(), Map.of(), run1);
        assertThat(repo.placesWithMoments(REGION)).isEqualTo(2);

        staging.retire("Q2");

        assertThat(repo.placesWithMoments(REGION)).isEqualTo(1);
    }

    private void place(String qid, String region) {
        staging.place(qid, 47.6, -122.3, run1);
        jdbc.sql("update staging.place set region_code = :r where qid = :q").param("r", region).param("q", qid)
                .update();
    }

    private void externalId(String qid, String property, String value) {
        jdbc.sql("insert into staging.place_external_id (qid, property, value) values (:q, :p, :v)")
                .param("q", qid).param("p", property).param("v", value).update();
    }

    /** A session of an artist whose MusicBrainz ID is {@code "mbid-" + artist}. */
    private static Moment session(String artist, String begin, String end) {
        MomentDate date = MomentDate.of(begin, end).orElseThrow();
        return new Moment(MomentKind.SESSION, new Credit(artist, artist, "mbid-" + artist), null, date,
                artist + " recorded here " + date.phrase() + ".", "https://musicbrainz.org/place/v-" + artist,
                "mbid-" + artist);
    }

    private List<String> momentKeys() {
        return rows("select qid || '-' || position from staging.music_moment order by 1");
    }

    private List<String> endKeys() {
        return rows("select qid from staging.venue_end order by 1");
    }

    private List<String> everything() {
        return rows("""
                select m::text from staging.music_moment m
                union all select e::text from staging.venue_end e
                order by 1""");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
