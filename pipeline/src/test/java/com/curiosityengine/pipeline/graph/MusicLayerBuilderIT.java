package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because the order of the builders' steps matters. */
class MusicLayerBuilderIT extends PostgresTestBase {

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private StagingFixtures fixtures;
    private long runId;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    @Test
    void copiesMomentsOfCurrentPlaces() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        place("Q3", 49.0);
        fixtures.topic("Q100", runId);
        fixtures.moment("Q1", 1, "release", "mbid-a", "Q100", runId);
        fixtures.moment("Q1", 2, "event", null, null, runId);
        jdbc.sql("update staging.music_moment set happened_on = '1963-06-20' where qid = 'Q1' and position = 1")
                .update();
        fixtures.venueEnd("Q1", "1968-08", runId);
        for (String retired : List.of("Q2", "Q3")) {
            fixtures.moment(retired, 1, "session", "mbid-b", null, runId);
            fixtures.venueEnd(retired, "1970", runId);
            fixtures.retire(retired);
        }
        // Q3 is still in the graph, but as a topic, and topics get no music.
        fixtures.topic("Q3", runId);
        fixtures.link("Q1", "P361", "Q3");

        GraphStats stats = rebuild();

        assertThat(rows("select kind from curated.item where qid = 'Q3'")).containsExactly("topic");
        assertThat(rows("""
                select concat_ws('|', qid, position, kind, coalesce(artist_name, '-'), coalesce(artist_mbid, '-'),
                                 coalesce(artist_qid, '-'), title, coalesce(happened_on::text, '-'), happened_year,
                                 text, source_url, license)
                from curated.music_moment order by position""")).containsExactly(
                "Q1|1|release|Artist mbid-a|mbid-a|Q100|Title 1|1963-06-20|1963|Moment 1 of Q1."
                        + "|https://musicbrainz.org/release/Q1-1|CC0-1.0",
                "Q1|2|event|-|-|-|Title 2|-|1963|Moment 2 of Q1.|https://musicbrainz.org/event/Q1-2|CC0-1.0");
        assertThat(rows("select concat_ws('|', qid, ended_on, source_url, license) from curated.venue_end"))
                .containsExactly("Q1|1968-08|https://musicbrainz.org/place/Q1|CC0-1.0");
        assertThat(stats.reasons().placesWithMoments()).as("a place with two moments counts once").isEqualTo(1);
    }

    @Test
    void artistEdgeOnlyWhenTheArtistIsCurated() {
        place("Q1", 47.0);
        fixtures.topic("Q100", runId);
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", runId);
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q200", runId); // Wikidata did not deliver Q200
        fixtures.moment("Q1", 3, "session", "mbid-c", null, runId);

        GraphStats stats = rebuild();

        assertThat(jdbc.sql("select src_qid, dst_qid, edge_type, property, distance_m from curated.edge").query()
                .singleRow())
                .containsEntry("src_qid", "Q1").containsEntry("dst_qid", "Q100")
                .containsEntry("edge_type", "recorded_here").containsEntry("property", null)
                .containsEntry("distance_m", null);
        assertThat(stats.edgesByType()).containsEntry("recorded_here", 1);
        assertThat(rows("""
                select concat_ws('|', artist_name, artist_mbid, coalesce(artist_qid, '-'))
                from curated.music_moment order by position""")).as("the moments and the names stay")
                .containsExactly("Artist mbid-a|mbid-a|Q100", "Artist mbid-b|mbid-b|-", "Artist mbid-c|mbid-c|-");
    }

    @Test
    void twoVenuesShareAnArtist() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        fixtures.topic("Q100", runId);
        fixtures.artistMoment("Q1", "Q100", runId);
        fixtures.artistMoment("Q2", "Q100", runId);

        GraphStats stats = rebuild();

        assertThat(artistEdges()).containsExactly("Q1-Q100", "Q2-Q100");
        assertThat(stats.topics()).isEqualTo(1);
    }

    @Test
    void twoArtistIdsWithOneItemGiveOneEdge() {
        place("Q1", 47.0);
        fixtures.topic("Q100", runId);
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", runId);
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q100", runId);

        rebuild();

        assertThat(artistEdges()).containsExactly("Q1-Q100");
        assertThat(rows("select artist_mbid from curated.music_moment order by position"))
                .containsExactly("mbid-a", "mbid-b");
    }

    @Test
    void placeThatIsItsOwnArtistHasNoEdge() {
        place("Q1", 47.0);
        fixtures.artistMoment("Q1", "Q1", runId);

        rebuild();

        assertThat(artistEdges()).isEmpty();
        assertThat(rows("select artist_qid from curated.music_moment")).containsExactly("Q1");
    }

    @Test
    void rebuildReplacesTheLayer() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        fixtures.topic("Q100", runId);
        fixtures.topic("Q200", runId);
        fixtures.wikipediaTitle("Q100", "Title Q100"); // artists people know, so the places get a hook
        fixtures.wikipediaTitle("Q200", "Title Q200");
        fixtures.artistMoment("Q1", "Q100", runId);
        fixtures.artistMoment("Q2", "Q100", runId);
        // The closing dates are at places of their own: a closed place gets no hook.
        place("Q3", 49.0);
        place("Q4", 50.0);
        fixtures.venueEnd("Q3", "1968", runId);
        fixtures.venueEnd("Q4", "1970", runId);
        rebuild();
        assertThat(artistEdges()).containsExactly("Q1-Q100", "Q2-Q100");
        assertThat(rows("select qid || ' ' || text from curated.place_hook order by 1"))
                .containsExactly("Q1 Moment 1 of Q1.", "Q2 Moment 1 of Q2.");

        jdbc.sql("update staging.music_moment set artist_qid = 'Q200', text = 'Changed.' where qid = 'Q1'").update();
        jdbc.sql("update staging.venue_end set ended_on = '1968-08' where qid = 'Q3'").update();
        fixtures.retire("Q2");
        fixtures.retire("Q4");
        GraphStats stats = rebuild();

        assertThat(artistEdges()).containsExactly("Q1-Q200");
        assertThat(rows("select qid || ' ' || text from curated.music_moment")).containsExactly("Q1 Changed.");
        assertThat(rows("select qid || ' ' || ended_on from curated.venue_end")).containsExactly("Q3 1968-08");
        assertThat(rows("select qid || ' ' || text from curated.place_hook")).containsExactly("Q1 Changed.");
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(1, 1, 0, 0, 0, 0, 0));
    }

    @Test
    void buildWorksWithoutAnyMusic() {
        place("Q1", 47.0);

        GraphStats stats = rebuild();

        assertThat(rows("select qid from curated.item")).containsExactly("Q1");
        assertThat(rows("select qid from curated.music_moment")).isEmpty();
        assertThat(rows("select qid from curated.venue_end")).isEmpty();
        assertThat(rows("select qid from curated.place_hook")).isEmpty();
        assertThat(stats.edgesByType()).isEmpty();
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(0, 0, 0, 0, 0, 0, 0));
    }

    @Test
    void tablesRejectRowsThatBreakTheRules() {
        place("Q1", 47.0);
        fixtures.topic("Q100", runId);
        fixtures.artistMoment("Q1", "Q100", runId);
        fixtures.venueEnd("Q1", "1968", runId);
        rebuild();

        assertRejected("update curated.music_moment set position = 4", "music_moment_position_in_range");
        assertRejected("update curated.music_moment set kind = 'rumor'", "music_moment_kind_known");
        assertRejected("update curated.music_moment set license = 'ODbL-1.0'", "music_moment_license_cc0");
        assertRejected("update curated.music_moment set happened_year = null",
                "music_moment_session_has_artist_and_year");
        assertRejected("update curated.music_moment set kind = 'release'", "music_moment_release_or_event_has_title");
        assertRejected("update curated.music_moment set artist_mbid = null", "music_moment_artist_qid_needs_mbid");
        assertRejected("update curated.music_moment set artist_qid = 'Q999'", "music_moment_artist_qid_fkey");
        assertRejected("update curated.venue_end set license = 'ODbL-1.0'", "venue_end_license_cc0");
    }

    private void assertRejected(String sql, String constraint) {
        assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql)
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    /** Places with different latitudes are too far apart to be neighbors. */
    private void place(String qid, double lat) {
        fixtures.place(qid, lat, -122.3, runId);
    }

    private GraphStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId));
    }

    private List<String> artistEdges() {
        return rows("select src_qid || '-' || dst_qid from curated.edge where edge_type = 'recorded_here' order by 1");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
