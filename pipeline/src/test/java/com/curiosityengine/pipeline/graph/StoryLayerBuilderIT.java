package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.story.StoryProperties;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because the order of the builders' steps matters. */
@TestPropertySource(properties = "curiosity.stories.approved-picker=test-model/1")
class StoryLayerBuilderIT extends PostgresTestBase {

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
    void approvedHooksAreCopied() {
        place("Q1", 47.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.image("Q1", "pd", runId); // a summary and a picture make the place one to suggest
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);

        GraphStats stats = rebuild();

        assertThat(storyHooks()).containsExactly(
                "Q1|A ship sank here.|https://en.wikipedia.org/wiki/Title_Q1|42|CC-BY-SA-4.0");
        assertThat(rows("select concat_ws('|', qid, kind, text, source_url, license) from curated.place_hook"))
                .containsExactly(
                        "Q1|history|A ship sank here.|https://en.wikipedia.org/wiki/Title_Q1|CC-BY-SA-4.0");
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(0, 0, 0, 0, 1, 0, 0));
    }

    @Test
    void nothingIsCopiedWhenNoPickerIsApproved() {
        place("Q1", 47.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);
        rebuild();
        assertThat(storyHooks()).hasSize(1);

        StoryLayerBuilder unapproved = new StoryLayerBuilder(jdbc,
                new StoryProperties(List.of("Q1"), 1, 0, ""));
        tx.executeWithoutResult(status -> {
            jdbc.sql("delete from curated.place_hook").update();
            unapproved.clear();
            unapproved.rebuild();
        });

        assertThat(storyHooks()).isEmpty();
        assertThat(unapproved.leftOut()).isEqualTo(new StoryLayerBuilder.LeftOut(1, 0));
    }

    @Test
    void hooksOfAnotherPromptVersionStayOut() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        place("Q3", 49.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.summary("Q2", ". A ship sank here.", runId);
        fixtures.summary("Q3", ". A ship sank here.", runId);
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 2, runId);
        fixtures.storyHook("Q2", "A ship sank here.", "other-model", 1, runId);
        fixtures.storyHook("Q3", "A ship sank here.", "test-model", 11, runId);

        rebuild();

        assertThat(storyHooks()).isEmpty();
    }

    @Test
    void hookWhoseSentenceIsGoneIsLeftOut() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        place("Q3", 49.0);
        fixtures.summary("Q1", ". It was rebuilt.", runId);
        fixtures.image("Q1", "pd", runId); // a summary and a picture make the place one to suggest
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);
        // Read as a "like" pattern, the sentence would match this summary.
        fixtures.summary("Q2", ". A 100 percent true story.", runId);
        fixtures.image("Q2", "pd", runId);
        fixtures.storyHook("Q2", "A 100% true story.", "test-model", 1, runId);
        fixtures.storyHook("Q3", "A ship sank here.", "test-model", 1, runId); // no summary at all

        GraphStats stats = rebuild();

        assertThat(storyHooks()).isEmpty();
        assertThat(rows("select qid from curated.place_hook")).isEmpty();
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(0, 0, 0, 0, 0, 0, 3));
    }

    @Test
    void newRevisionWithTheSameSentenceIsKept() {
        place("Q1", 47.0);
        fixtures.summary("Q1", ". It grew. A ship sank here.", runId);
        jdbc.sql("update staging.wikipedia_summary set revision_id = 43 where qid = 'Q1'").update();
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId); // picked from revision 42

        rebuild();

        assertThat(storyHooks()).containsExactly(
                "Q1|A ship sank here.|https://en.wikipedia.org/wiki/Title_Q1|42|CC-BY-SA-4.0");
    }

    @Test
    void unapprovedAndStaleAreCounted() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        place("Q3", 49.0);
        place("Q4", 50.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.image("Q1", "pd", runId); // a summary and a picture make the place one to suggest
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);
        fixtures.storyHook("Q2", "Gone.", "test-model", 1, runId); // stale
        fixtures.storyHook("Q3", "Gone.", "test-model", 2, runId); // both, and counted as unapproved only
        fixtures.summary("Q4", ". A ship sank here.", runId);
        fixtures.storyHook("Q4", "A ship sank here.", "test-model", 2, runId);
        // Not curated places, so they count for nothing: a retired one, and a place that is now a topic.
        place("Q5", 51.0);
        fixtures.retire("Q5");
        fixtures.storyHook("Q5", "Gone.", "test-model", 2, runId);
        fixtures.topic("Q100", runId);
        fixtures.link("Q1", "P84", "Q100");
        fixtures.summary("Q100", ". A ship sank here.", runId);
        fixtures.storyHook("Q100", "A ship sank here.", "test-model", 1, runId);

        GraphStats stats = rebuild();

        assertThat(rows("select qid from curated.story_hook")).containsExactly("Q1");
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(0, 0, 0, 0, 1, 2, 1));
    }

    @Test
    void rebuildReplacesTheLayer() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.summary("Q2", ". A ship sank here.", runId);
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);
        fixtures.storyHook("Q2", "A ship sank here.", "test-model", 1, runId);
        rebuild();
        assertThat(rows("select qid from curated.story_hook order by qid")).containsExactly("Q1", "Q2");

        jdbc.sql("update staging.story_hook set sentence = 'Extract Q1.' where qid = 'Q1'").update();
        fixtures.retire("Q2");
        rebuild();

        assertThat(rows("select qid || ' ' || sentence from curated.story_hook")).containsExactly("Q1 Extract Q1.");
    }

    @Test
    void tableRejectsRowsThatBreakTheRules() {
        place("Q1", 47.0);
        fixtures.summary("Q1", ". A ship sank here.", runId);
        fixtures.storyHook("Q1", "A ship sank here.", "test-model", 1, runId);
        rebuild();

        assertRejected("update curated.story_hook set license = 'CC0-1.0'", "story_hook_license_cc_by_sa");
        assertRejected("update curated.story_hook set qid = 'Q999'", "story_hook_qid_fkey");
        assertRejected("update curated.story_hook set sentence = null", "sentence");
        assertRejected("insert into curated.story_hook select * from curated.story_hook", "story_hook_pkey");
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

    private List<String> storyHooks() {
        return rows("""
                select concat_ws('|', qid, sentence, source_url, revision_id, license) from curated.story_hook
                order by qid""");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
