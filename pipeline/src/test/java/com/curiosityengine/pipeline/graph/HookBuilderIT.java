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
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because hooks are chosen from what the other builders wrote. */
@TestPropertySource(properties = "curiosity.stories.approved-picker=test-model/1")
class HookBuilderIT extends PostgresTestBase {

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
        fixtures.topic("Q100", runId);
        fixtures.topic("Q200", runId);
    }

    @Test
    void hookPrefersAKnownArtist() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", "mbid-a", "Q999", runId); // Wikidata did not deliver Q999
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q100", runId);
        fixtures.moment("Q1", 3, "session", "mbid-c", "Q200", runId); // known too, but later
        place("Q2");
        fixtures.moment("Q2", 1, "session", "mbid-d", null, runId);
        fixtures.moment("Q2", 2, "release", "mbid-e", "Q200", runId);

        ReasonStats stats = rebuild();

        assertThat(hooks()).containsExactly(
                "Q1|music|Moment 2 of Q1.|https://musicbrainz.org/session/Q1-2|CC0-1.0",
                "Q2|music|Moment 2 of Q2.|https://musicbrainz.org/release/Q2-2|CC0-1.0");
        assertThat(stats).isEqualTo(new ReasonStats(2, 2, 0, 0, 0, 0, 0));
    }

    @Test
    void hookFallsBackToTheFirstMoment() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", null, null, runId);
        fixtures.moment("Q1", 2, "session", "mbid-a", null, runId);
        place("Q2");
        fixtures.moment("Q2", 1, "event", null, null, runId);
        fixtures.moment("Q2", 2, "event", "mbid-b", "Q100", runId); // events have no artist, so one would not count

        ReasonStats stats = rebuild();

        assertThat(hooks()).containsExactly(
                "Q1|music|Moment 1 of Q1.|https://musicbrainz.org/release/Q1-1|CC0-1.0",
                "Q2|music|Moment 1 of Q2.|https://musicbrainz.org/event/Q2-1|CC0-1.0");
        assertThat(stats).isEqualTo(new ReasonStats(2, 2, 0, 0, 0, 0, 0));
    }

    @Test
    void placeWithoutAMomentHasNoHook() {
        place("Q1");
        fixtures.artistMoment("Q1", "Q100", runId);
        place("Q2");
        fixtures.venueEnd("Q2", "1968", runId); // that it closed is a fact, not a reason to go

        ReasonStats stats = rebuild();

        assertThat(rows("select qid from curated.place_hook")).containsExactly("Q1");
        assertThat(stats).isEqualTo(new ReasonStats(1, 1, 0, 0, 0, 0, 0));
    }

    @Test
    void booksNeverBecomeAHook() {
        place("Q1"); // a town with books and no music
        fixtures.book("OL1W", runId);
        fixtures.bookLink("Q1", "OL1W", "about_place", 1);

        ReasonStats stats = rebuild();

        assertThat(rows("select qid from curated.book_link")).containsExactly("Q1");
        assertThat(rows("select qid from curated.place_hook")).isEmpty();
        assertThat(stats).isEqualTo(new ReasonStats(0, 0, 1, 0, 0, 0, 0));
    }

    @Test
    void historyBeatsAnUnknownArtist() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", "mbid-a", null, runId);
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q999", runId); // Wikidata did not deliver Q999
        fixtures.moment("Q1", 3, "event", "mbid-c", "Q100", runId); // events have no artist, so one would not count
        story("Q1");

        ReasonStats stats = rebuild();

        assertThat(hooks()).containsExactly(
                "Q1|history|A ship sank here.|https://en.wikipedia.org/wiki/Title_Q1|CC-BY-SA-4.0");
        assertThat(stats).isEqualTo(new ReasonStats(1, 0, 0, 0, 1, 0, 0));
    }

    @Test
    void knownArtistBeatsHistory() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", "mbid-a", null, runId);
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q100", runId);
        story("Q1");

        ReasonStats stats = rebuild();

        assertThat(hooks()).containsExactly(
                "Q1|music|Moment 2 of Q1.|https://musicbrainz.org/session/Q1-2|CC0-1.0");
        assertThat(stats).isEqualTo(new ReasonStats(1, 1, 0, 0, 0, 0, 0));
    }

    @Test
    void tableRejectsRowsThatBreakTheRules() {
        place("Q1");
        fixtures.artistMoment("Q1", "Q100", runId);
        rebuild();

        assertRejected("update curated.place_hook set kind = 'rumor'", "place_hook_kind_known");
        assertRejected("update curated.place_hook set license = 'ODbL-1.0'", "place_hook_license_of_kind");
        assertRejected("update curated.place_hook set kind = 'history'", "place_hook_license_of_kind");
        assertRejected("insert into curated.place_hook select * from curated.place_hook", "place_hook_pkey");
    }

    private void assertRejected(String sql, String constraint) {
        assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql)
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    private void story(String qid) {
        fixtures.summary(qid, ". A ship sank here.", runId);
        fixtures.storyHook(qid, "A ship sank here.", "test-model", 1, runId);
    }

    private void place(String qid) {
        fixtures.place(qid, 47.6, -122.3, runId);
    }

    private ReasonStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId)).reasons();
    }

    private List<String> hooks() {
        return rows("select concat_ws('|', qid, kind, text, source_url, license) from curated.place_hook order by qid");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
