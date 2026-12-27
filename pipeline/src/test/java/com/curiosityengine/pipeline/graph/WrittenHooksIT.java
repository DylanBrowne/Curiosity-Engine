package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.WrittenHookCheck.Problem;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The file has the same hook for Q1 and Q3, one for Q9 that rests on the body of its article, says that Q2 has none, and does
 * not know any other place.
 */
@TestPropertySource(properties = "curiosity.graph.written-hooks=classpath:hooks/some-hooks.tsv")
class WrittenHooksIT extends PostgresTestBase {

    private static final String ITS_WORDS = ". A whale skeleton hangs over the stairs.";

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
    void writtenHookIsPublished() {
        place("Q1", ITS_WORDS);

        WrittenHookStats stats = rebuild();

        assertThat(hooks()).containsExactly("Q1|written|A whale skeleton hangs over the stairs."
                + "|https://en.wikipedia.org/wiki/Title_Q1|CC-BY-SA-4.0");
        assertThat(stats).isEqualTo(new WrittenHookStats(1, new TreeMap<>(), List.of()));
    }

    @Test
    void placeWithoutAReasonToGoGetsNone() {
        place("Q2", ITS_WORDS);

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(0, new TreeMap<>(), List.of()));
        assertThat(hooks()).isEmpty();
    }

    /** Somebody wrote it because the music of the past is no reason to go there: a zoo where a band played once. */
    @Test
    void writtenHookReplacesTheMusicHook() {
        placeWithMusic("Q1", ITS_WORDS);

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(1, new TreeMap<>(), List.of()));
        assertThat(hooks()).containsExactly("Q1|written|A whale skeleton hangs over the stairs."
                + "|https://en.wikipedia.org/wiki/Title_Q1|CC-BY-SA-4.0");
    }

    @Test
    void musicHookStaysWithoutAWrittenOneThatFits() {
        placeWithMusic("Q1", ". A whale skeleton hung over the stairs."); // no longer the words the hook rests on
        placeWithMusic("Q2", ITS_WORDS); // the file says that there is none
        placeWithMusic("Q4", ITS_WORDS); // the file does not know it, and nobody has to write one

        assertThat(rebuild()).isEqualTo(
                new WrittenHookStats(0, new TreeMap<>(Map.of(Problem.QUOTE, List.of("Q1"))), List.of()));
        assertThat(hooks()).hasSize(3).allMatch(hook -> hook.contains("|music|"));
    }

    private void placeWithMusic(String qid, String restOfTheSummary) {
        String artist = "Q10" + qid.substring(1);
        fixtures.topic(artist, runId);
        fixtures.wikipediaTitle(artist, "Title " + artist);
        place(qid, restOfTheSummary);
        fixtures.moment(qid, 1, "session", "mbid-" + qid, artist, runId);
    }

    @Test
    void placeThatIsNotSuggestedGetsNone() {
        place("Q1", ITS_WORDS);
        fixtures.venueEnd("Q1", "1968", runId);

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(0, new TreeMap<>(), List.of()));
        assertThat(hooks()).isEmpty();
    }

    @Test
    void isLeftOutWhenItsWordsChange() {
        place("Q1", ". A whale skeleton hung over the stairs.");
        place("Q3", ITS_WORDS);

        WrittenHookStats stats = rebuild();

        assertThat(stats).isEqualTo(new WrittenHookStats(1, new TreeMap<>(Map.of(Problem.QUOTE, List.of("Q1"))), List.of()));
        assertThat(hooks()).singleElement().asString().startsWith("Q3|written|");
    }

    @Test
    void hookFromTheBodyOfTheArticleIsPublished() {
        place("Q9", " is a museum.");
        fixtures.article("Q9", "Extract Q9 is a museum.\n\n\n== Tower ==\nA brass bell from 1911 rings at noon.", runId);

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(1, new TreeMap<>(), List.of()));
        assertThat(hooks()).containsExactly("Q9|written|A brass bell from 1911 rings at noon."
                + "|https://en.wikipedia.org/wiki/Title_Q9|CC-BY-SA-4.0");
    }

    /** Somebody wrote it from an article that {@code enrich} has not fetched, or an edit removed the words. */
    @Test
    void hookIsLeftOutWithoutItsArticle() {
        place("Q9", " is a museum.");

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(0, new TreeMap<>(Map.of(Problem.QUOTE, List.of("Q9"))), List.of()));

        fixtures.article("Q9", "Extract Q9 is a museum.\n\n\n== Tower ==\nA brass bell rang at noon until 1950.", runId);

        assertThat(rebuild()).isEqualTo(new WrittenHookStats(0, new TreeMap<>(Map.of(Problem.QUOTE, List.of("Q9"))), List.of()));
        assertThat(hooks()).isEmpty();
    }

    @Test
    void staysWhenOtherWordsChange() {
        place("Q1", " is a museum with a new roof" + ITS_WORDS + " It opened in 1962.");

        assertThat(rebuild().published()).isEqualTo(1);
    }

    @Test
    void namesPlacesWithoutALine() {
        place("Q1", ITS_WORDS);
        place("Q2", ITS_WORDS);
        place("Q4", ITS_WORDS);
        place("Q5", ITS_WORDS);
        place("Q6", ITS_WORDS);
        fixtures.venueEnd("Q6", "1968", runId); // not suggested, so nobody has to read it
        fixtures.place("Q7", 47.6, -122.3, runId);
        fixtures.moment("Q7", 1, "event", null, null, runId); // suggested, but there is no summary to write from
        place("Q8", ITS_WORDS);
        fixtures.moment("Q8", 1, "event", null, null, runId); // suggested already, and still without a hook

        assertThat(rebuild().withoutLine()).containsExactly("Q4", "Q5", "Q8");
    }

    @Test
    void suggestionKnowsWhetherItHasAHook() {
        fixtures.topic("Q100", runId);
        fixtures.wikipediaTitle("Q100", "Title Q100");
        place("Q1", ITS_WORDS);
        place("Q2", ITS_WORDS);
        place("Q4", ITS_WORDS);
        fixtures.moment("Q4", 1, "session", "mbid-a", "Q100", runId);

        rebuild();

        assertThat(jdbc.sql("select qid || '|' || has_hook from curated.suggestion order by qid")
                .query(String.class)
                .list()).containsExactly("Q1|true", "Q2|false", "Q4|true");
    }

    /** A place that may be suggested. */
    private void place(String qid, String restOfTheSummary) {
        fixtures.place(qid, 47.6, -122.3, runId);
        fixtures.summary(qid, restOfTheSummary, runId);
        fixtures.image(qid, "cc0", runId);
    }

    private WrittenHookStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId)).writtenHooks();
    }

    private List<String> hooks() {
        return jdbc.sql("""
                select qid || '|' || kind || '|' || text || '|' || source_url || '|' || license
                from curated.place_hook order by qid
                """).query(String.class).list();
    }
}
