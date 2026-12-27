package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedEnrichmentRepositoryIT extends PostgresTestBase {

    @Autowired StagedEnrichmentRepository repo;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long run1;
    long run2;

    @BeforeEach
    void setUp() {
        new StagingFixtures(jdbc).clearAll();
        run1 = runs.start("enrich", null);
        run2 = runs.start("enrich", null);
    }

    private static WikipediaSummary summary(String extract) {
        return new WikipediaSummary("Space Needle", 123L, 456L, extract,
                "https://en.wikipedia.org/wiki/Space_Needle", "CC-BY-SA-4.0");
    }

    private static ItemImage image(String artist) {
        return new ItemImage("A.jpg", "https://t/A.jpg", "https://o/A.jpg", "https://d/A", "cc-by-sa-4.0",
                "CC BY-SA 4.0", "https://license", true, artist, "Own work");
    }

    @Test
    void unchangedUpsertKeepsRunIdAndUpdatedAt() {
        assertThat(repo.upsertSummary("Q1", summary("x"), run1)).isTrue();
        assertThat(repo.upsertImage("Q1", image("Ann"), run1)).isTrue();
        jdbc.sql("update staging.wikipedia_summary set updated_at = now() - interval '1 day'").update();
        jdbc.sql("update staging.item_image set updated_at = now() - interval '1 day'").update();

        assertThat(repo.upsertSummary("Q1", summary("x"), run2)).isFalse();
        assertThat(repo.upsertImage("Q1", image("Ann"), run2)).isFalse();

        assertThat(jdbc.sql("select source_run_id from staging.wikipedia_summary").query(Long.class).single())
                .isEqualTo(run1);
        assertThat(jdbc.sql("select source_run_id from staging.item_image").query(Long.class).single())
                .isEqualTo(run1);
        assertThat(jdbc.sql("select count(*) from staging.wikipedia_summary where updated_at < now() - interval '12 hours'")
                .query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from staging.item_image where updated_at < now() - interval '12 hours'")
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void unchangedArticleIsNotWrittenAgain() {
        assertThat(repo.upsertArticle("Q1", summary("The whole article."), run1)).isTrue();
        assertThat(repo.upsertArticle("Q1", summary("The whole article."), run2)).isFalse();
        assertThat(articleOfQ1()).containsEntry("source_run_id", run1);

        assertThat(repo.upsertArticle("Q1", summary("The whole article, edited."), run2)).isTrue();
        assertThat(articleOfQ1()).containsEntry("source_run_id", run2).containsEntry("revision_id", 456L)
                .containsEntry("full_text", "The whole article, edited.");
    }

    private Map<String, Object> articleOfQ1() {
        return jdbc.sql("select revision_id, full_text, source_run_id from staging.wikipedia_article where qid = 'Q1'")
                .query().singleRow();
    }

    @Test
    void onlyListedArticlesStay() {
        repo.upsertSummary("Q1", summary("x"), run1);
        for (String q : List.of("Q1", "Q2", "Q3")) {
            repo.upsertArticle(q, summary("x"), run1);
        }

        assertThat(repo.deleteArticlesNotIn(List.of("Q1", "Q9"))).isEqualTo(2);
        assertThat(repo.deleteArticlesNotIn(List.of())).isEqualTo(1);
        assertThat(repo.summaryCount()).isEqualTo(1);
    }

    @Test
    void changedUpsertReturnsTrue() {
        repo.upsertSummary("Q1", summary("x"), run1);
        repo.upsertImage("Q1", image("Ann"), run1);

        assertThat(repo.upsertSummary("Q1", summary("y"), run2)).isTrue();
        assertThat(repo.upsertImage("Q1", image("Bob"), run2)).isTrue();

        assertThat(jdbc.sql("select extract from staging.wikipedia_summary").query(String.class).single())
                .isEqualTo("y");
        assertThat(jdbc.sql("select page_id from staging.wikipedia_summary").query(Long.class).single())
                .isEqualTo(123L);
        assertThat(jdbc.sql("select source_run_id from staging.wikipedia_summary").query(Long.class).single())
                .isEqualTo(run2);
        assertThat(jdbc.sql("select artist from staging.item_image").query(String.class).single()).isEqualTo("Bob");
    }

    @Test
    void nullAndValueTransitionsAreChangesButNullToNullIsNot() {
        // Plain "<>" treats a comparison with NULL as unknown; "is distinct from" must catch both directions.
        assertThat(repo.upsertImage("Q1", image(null), run1)).isTrue();
        assertThat(repo.upsertImage("Q1", image(null), run1)).as("null -> null").isFalse();
        assertThat(repo.upsertImage("Q1", image("Ann"), run1)).as("null -> value").isTrue();
        assertThat(repo.upsertImage("Q1", image(null), run2)).as("value -> null").isTrue();

        assertThat(jdbc.sql("select artist, source_run_id from staging.item_image where qid = 'Q1'").query().singleRow())
                .containsEntry("artist", null).containsEntry("source_run_id", run2);
    }

    @Test
    void deleteNotInKeepsListed() {
        for (String q : List.of("Q1", "Q2", "Q3")) {
            repo.upsertSummary(q, summary("x"), run1);
            repo.upsertImage(q, image("Ann"), run1);
        }

        assertThat(repo.deleteSummariesNotIn(List.of("Q1", "Q3"))).isEqualTo(1);
        assertThat(repo.deleteImagesNotIn(List.of("Q1"))).isEqualTo(2);
        assertThat(repo.summaryCount()).isEqualTo(2);
        assertThat(repo.imageCount()).isEqualTo(1);

        assertThat(repo.deleteSummariesNotIn(List.of())).isEqualTo(2);
        assertThat(repo.deleteImagesNotIn(List.of())).isEqualTo(1);
        assertThat(repo.summaryCount()).isZero();
        assertThat(repo.imageCount()).isZero();
    }

    @Test
    void deleteByQidRemovesOnlyListed() {
        for (String q : List.of("Q1", "Q2")) {
            repo.upsertSummary(q, summary("x"), run1);
            repo.upsertImage(q, image("Ann"), run1);
        }

        assertThat(repo.deleteSummaries(List.of("Q1", "Q9"))).isEqualTo(1);
        assertThat(repo.deleteImages(List.of())).isZero();
        assertThat(repo.deleteImages(List.of("Q2"))).isEqualTo(1);
        assertThat(repo.summaryCount()).isEqualTo(1);
        assertThat(repo.imageCount()).isEqualTo(1);
    }

    @Test
    void countsReflectRows() {
        assertThat(repo.summaryCount()).isZero();
        assertThat(repo.imageCount()).isZero();
        repo.upsertSummary("Q1", summary("x"), run1);
        repo.upsertSummary("Q2", summary("x"), run1);
        repo.upsertImage("Q1", image("Ann"), run1);
        assertThat(repo.summaryCount()).isEqualTo(2);
        assertThat(repo.imageCount()).isEqualTo(1);
    }
}
