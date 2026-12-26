package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.time.LocalDate;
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
        fixtures.wikipediaTitle("Q100", "Title Q100");
        fixtures.wikipediaTitle("Q200", "Title Q200");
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
    void artistWithoutAnArticleGivesNoHook() {
        fixtures.topic("Q300", runId); // in the graph, but Wikipedia has no article about them
        place("Q1");
        fixtures.moment("Q1", 1, "release", null, null, runId);
        fixtures.moment("Q1", 2, "session", "mbid-a", null, runId);
        fixtures.moment("Q1", 3, "session", "mbid-b", "Q300", runId);
        place("Q2");
        fixtures.moment("Q2", 1, "release", "mbid-c", "Q999", runId); // Wikidata did not deliver Q999

        ReasonStats stats = rebuild();

        assertThat(hooks()).isEmpty();
        assertThat(stats).isEqualTo(new ReasonStats(2, 0, 0, 0, 0, 0, 0));
    }

    @Test
    void eventIsNeverAHook() {
        place("Q1");
        fixtures.moment("Q1", 1, "event", "mbid-a", "Q100", runId);

        rebuild();

        assertThat(hooks()).isEmpty();
    }

    @Test
    void bestKnownArtistWins() {
        fixtures.sitelinks("Q100", 5);
        fixtures.sitelinks("Q200", 80);
        place("Q1");
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", runId);
        fixtures.moment("Q1", 2, "session", "mbid-b", "Q200", runId);
        place("Q2"); // a place can be an artist too: it has no staging.topic row, so it counts as not known at all
        fixtures.wikipediaTitle("Q1", "Title Q1");
        fixtures.moment("Q2", 1, "session", "mbid-c", "Q1", runId);
        fixtures.moment("Q2", 2, "session", "mbid-a", "Q100", runId);
        place("Q3");
        fixtures.wikipediaTitle("Q2", "Title Q2");
        fixtures.moment("Q3", 1, "session", "mbid-d", "Q2", runId);

        rebuild();

        assertThat(hookTexts()).containsExactly("Q1|Moment 2 of Q1.", "Q2|Moment 2 of Q2.", "Q3|Moment 1 of Q3.");
    }

    @Test
    void placeThatIsNotSuggestedHasNoHook() {
        place("Q1");
        fixtures.artistMoment("Q1", "Q100", runId);
        story("Q1");
        fixtures.venueEnd("Q1", "1968", runId);

        rebuild();

        assertThat(rows("select qid from curated.suggestion")).isEmpty();
        assertThat(hooks()).isEmpty();
    }

    @Test
    void exactDaySaysPlayed() {
        place("Q1");
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", LocalDate.of(1992, 10, 4), runId);

        rebuild();

        assertThat(hooks()).containsExactly(
                "Q1|music|Topic Q100 played here on 4 October 1992.|https://musicbrainz.org/session/Q1-1|CC0-1.0");
    }

    @Test
    void liveAlbumIsNamed() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", "mbid-a", "Q100", LocalDate.of(1991, 10, 31), runId);
        momentText("Q1", "“Title 1” by Artist mbid-a was recorded here on 31 October 1991.");

        rebuild();

        assertThat(hooks()).containsExactly("Q1|music|Topic Q100 played here on 31 October 1991. You can still hear"
                + " that show on “Title 1”.|https://musicbrainz.org/release/Q1-1|CC0-1.0");
    }

    @Test
    void partlyRecordedReleaseKeepsItsText() {
        place("Q1");
        fixtures.moment("Q1", 1, "release", "mbid-a", "Q100", LocalDate.of(1991, 10, 31), runId);
        momentText("Q1", "“Title 1” by Artist mbid-a was partly recorded here on 31 October 1991.");

        rebuild();

        assertThat(hookTexts())
                .containsExactly("Q1|“Title 1” by Artist mbid-a was partly recorded here on 31 October 1991.");
    }

    /** A joint credit can name people by last name only. */
    @Test
    void artistIsNamedAsTheirItemIs() {
        jdbc.sql("update staging.topic set label = 'Evan Parker' where qid = 'Q100'").update();
        place("Q1");
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", LocalDate.of(2003, 5, 14), runId);
        jdbc.sql("update staging.music_moment set artist_name = 'Parker' where qid = 'Q1'").update();

        rebuild();

        assertThat(hookTexts()).containsExactly("Q1|Evan Parker played here on 14 May 2003.");
    }

    @Test
    void studioKeepsRecorded() {
        place("Q1");
        fixtures.placeTypes("Q1", "Q1", "Q746369"); // also a recording studio
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", LocalDate.of(1992, 10, 4), runId);
        place("Q2");
        fixtures.placeTypes("Q2", "Q14350"); // a radio station
        fixtures.moment("Q2", 1, "release", "mbid-b", "Q100", LocalDate.of(1991, 10, 31), runId);
        momentText("Q2", "“Title 1” was recorded here on 31 October 1991."); // outside a studio this would be reworded

        rebuild();

        assertThat(hookTexts()).containsExactly(
                "Q1|Moment 1 of Q1.", "Q2|“Title 1” was recorded here on 31 October 1991.");
    }

    @Test
    void withoutAnExactDayTheTextStays() {
        place("Q1");
        fixtures.moment("Q1", 1, "session", "mbid-a", "Q100", runId);

        rebuild();

        assertThat(hookTexts()).containsExactly("Q1|Moment 1 of Q1.");
    }

    @Test
    void placeWithoutAMomentHasNoHook() {
        place("Q1");
        fixtures.artistMoment("Q1", "Q100", runId);
        place("Q2");
        fixtures.venueEnd("Q2", "1968", runId); // that it closed is a fact, not a reason to go
        place("Q3");
        fixtures.summary("Q3", "", runId);
        fixtures.image("Q3", "pd", runId); // suggested, so only the missing moment keeps the hook away

        ReasonStats stats = rebuild();

        assertThat(rows("select qid from curated.suggestion order by qid")).containsExactly("Q1", "Q3");
        assertThat(rows("select qid from curated.place_hook")).containsExactly("Q1");
        assertThat(stats).isEqualTo(new ReasonStats(1, 1, 0, 0, 0, 0, 0));
    }

    @Test
    void booksNeverBecomeAHook() {
        place("Q1"); // a town with books and no music
        fixtures.summary("Q1", "", runId);
        fixtures.image("Q1", "pd", runId); // suggested, so only the lack of a reason keeps the hook away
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
        fixtures.image(qid, "pd", runId); // a summary and a picture make the place one to suggest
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

    private void momentText(String qid, String text) {
        jdbc.sql("update staging.music_moment set text = :text where qid = :q").param("text", text).param("q", qid)
                .update();
    }

    private List<String> hookTexts() {
        return rows("select concat_ws('|', qid, text) from curated.place_hook order by qid");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
