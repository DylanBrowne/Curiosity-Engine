package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.curiosityengine.pipeline.enrich.FakeMediaWiki.Article;
import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.UUID;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * The full articles in {@code enrich} (ADR 0013), end to end like {@link EnrichJobIT}. The file of written hooks says of
 * Q1 that it has no hook yet, has a hook about a bell for Q2, answers {@code no} for Q3, and knows no other place.
 */
@TestPropertySource(properties = "curiosity.graph.written-hooks=classpath:hooks/article-hooks.tsv")
class EnrichArticlesIT extends PostgresTestBase {

    private static final String BELL = "A brass bell from 1911 rings at noon.";
    private static final FakeWikidataServer SERVER = new FakeWikidataServer();
    private static final FakeMediaWiki WIKI = new FakeMediaWiki(SERVER);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.wikipedia.api-url", () -> SERVER.uri(FakeMediaWiki.WIKIPEDIA).toString());
        registry.add("curiosity.commons.api-url", () -> SERVER.uri(FakeMediaWiki.COMMONS).toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
    }

    @AfterAll
    static void stopServer() {
        SERVER.close();
    }

    @Autowired EnrichJob job;
    @Autowired BuildGraphJob graph;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private StagingFixtures fx;
    private long fixtureRun;
    private String suffix;
    private int requestsSeen;

    @BeforeEach
    void setUp() {
        fx = new StagingFixtures(jdbc);
        fx.clearAll();
        fixtureRun = runs.start("enrich-articles-it-fixture");
        suffix = " " + UUID.randomUUID();
        WIKI.reset();
        requestsSeen = SERVER.requests().size();
    }

    /** The fixture run stands in for the ingest that staged the places; close it like a real run. */
    @AfterEach
    void finishFixtureRun() {
        runs.succeed(fixtureRun);
    }

    @Test
    void fullArticleIsStagedForAPlaceThatNeedsIt() {
        place("Q1", 100, "A mill.", "== Inside ==\n" + BELL);

        EnrichResult result = job.run(false);

        assertThat(result.checks()).extracting(c -> c.name(), c -> c.passed()).containsExactly(
                tuple("summary_count_drop", true), tuple("image_count_drop", true), tuple("article_count_drop", true));
        assertThat(result.counts()).isEqualTo(new RunCounts(2, 2, 2, 0, 0, 0, 0, 0, 2));
        assertThat(jdbc.sql("select qid, revision_id, full_text, source_run_id from staging.wikipedia_article")
                .query().singleRow())
                .containsEntry("qid", "Q1").containsEntry("revision_id", 100L)
                .containsEntry("full_text", "A mill.\n\n\n== Inside ==\n" + BELL)
                .containsEntry("source_run_id", result.runId());
        assertThat(introductions()).containsExactly("Q1: A mill.");
    }

    @Test
    void topicsAndPlacesWithAHookGetNone() {
        place("Q2", 1, "A mill. " + BELL, "More.");
        place("Q3", 1, "A home.", "More.");
        fx.topic("Q10", fixtureRun);
        fx.link("Q3", "P84", "Q10");
        article("Q10", 1, "An architect.", "More.");

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(introductions()).hasSize(3);
        assertThat(articlesAskedFor()).isEmpty();
        assertThat(articles()).isEmpty();
    }

    @Test
    void unchangedArticleIsNotFetchedAgainAndAnEditedOneIs() {
        place("Q1", 1, "A mill.", "Old.");
        place("Q11", 1, "A park.", "Old.");
        job.run(false);
        assertThat(articlesAskedFor()).containsExactly(title("Q1"), title("Q11"));

        job.run(false);
        assertThat(articlesAskedFor()).isEmpty();

        article("Q11", 2, "A park.", "New.");
        EnrichResult third = job.run(false);

        assertThat(articlesAskedFor()).containsExactly(title("Q11"));
        assertThat(articles()).containsExactly("Q1: A mill.\n\n\nOld.", "Q11: A park.\n\n\nNew.");
        assertThat(third.counts().enriched()).as("introduction with a new revision, and article").isEqualTo(2);
    }

    /** 1,525 articles take at least 25 minutes, so a run may well break off. */
    @Test
    void aRunThatBrokeOffGoesOn() {
        for (String qid : List.of("Q11", "Q12", "Q13")) {
            place(qid, 1, "A park.", "More.");
        }
        WIKI.failAfterArticles(1);

        assertThatThrownBy(() -> job.run(false)).isInstanceOf(UpstreamException.class).hasMessageContaining("503");

        assertThat(jdbc.sql("select status from ops.pipeline_runs where job_name = 'enrich' order by id desc limit 1")
                .query(String.class).single()).isEqualTo("FAILED");
        assertThat(introductions()).isEmpty();
        assertThat(articles()).isEmpty();
        assertThat(articlesAskedFor()).startsWith(title("Q11"), title("Q12")).doesNotContain(title("Q13"));

        WIKI.failAfterArticles(Integer.MAX_VALUE);
        assertThat(job.run(false).written()).isTrue();

        assertThat(articlesAskedFor()).containsExactly(title("Q12"), title("Q13"));
        assertThat(articles()).hasSize(3);
    }

    @Test
    void articleOfAnotherItemIsRejectedAlone() {
        fivePlaces();
        WIKI.articleItems.put(title("Q13"), "Q999");

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(rejections(result)).containsExactly(tuple("wikipedia-article", "Q13", "wikipedia: sitelink mismatch"));
        assertThat(introductions()).hasSize(5);
        assertThat(articles()).hasSize(4).noneMatch(a -> a.startsWith("Q13"));
    }

    @Test
    void articleThatVanishedIsRejectedAlone() {
        fivePlaces();
        WIKI.failAfterArticles(0); // so that raw has the introductions, and no article yet
        assertThatThrownBy(() -> job.run(false)).isInstanceOf(UpstreamException.class);
        WIKI.failAfterArticles(Integer.MAX_VALUE);
        WIKI.vanished.add(title("Q13"));

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(rejections(result)).containsExactly(tuple("wikipedia-article", "Q13", "wikipedia: page missing"));
        assertThat(introductions()).hasSize(5);
        assertThat(articles()).hasSize(4);
    }

    /** Raw still has the article from before, and nobody may read it as today's. */
    @Test
    void olderArticleDoesNotOutliveThePage() {
        fivePlaces();
        job.run(false);
        article("Q13", 2, "A new park.", "New.");
        WIKI.failAfterArticles(0); // so that raw has the new introduction, and only the old article
        assertThatThrownBy(() -> job.run(false)).isInstanceOf(UpstreamException.class);
        WIKI.failAfterArticles(Integer.MAX_VALUE);
        WIKI.vanished.add(title("Q13"));

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(rejections(result)).containsExactly(tuple("wikipedia-article", "Q13", "wikipedia: page missing"));
        assertThat(introductions()).hasSize(5);
        assertThat(articles()).hasSize(4).noneMatch(a -> a.startsWith("Q13"));
    }

    /** Otherwise a mistake in reading the articles would take hundreds of hooks out of the app, with only a warning. */
    @Test
    void tooFewArticlesStopTheRun() {
        List<String> qids = List.of("Q11", "Q12", "Q13", "Q14", "Q15", "Q16", "Q17", "Q18", "Q19", "Q20");
        qids.forEach(qid -> place(qid, 1, "A park.", "Old."));
        job.run(false);
        List<String> introductionsBefore = introductions();
        List<String> articlesBefore = articles();
        qids.forEach(qid -> article(qid, 2, "A new park.", "New."));
        List.of("Q11", "Q12", "Q13").forEach(qid -> WIKI.articleItems.put(title(qid), "Q999"));
        fx.imageFile("Q11", "Park" + suffix + ".jpg");
        WIKI.files.put("Park" + suffix + ".jpg", "pd");

        EnrichResult stopped = job.run(false);

        assertThat(stopped.written()).isFalse();
        assertThat(jdbc.sql("select status, error_message from ops.pipeline_runs where id = :id")
                .param("id", stopped.runId()).query().singleRow())
                .containsEntry("status", "FAILED")
                .containsEntry("error_message", "article_count_drop: 7 of 10 (70%) < 80%");
        assertThat(rejections(stopped)).hasSize(3).allSatisfy(r ->
                assertThat(r.toList()).startsWith("wikipedia-article"));
        assertThat(introductions()).isEqualTo(introductionsBefore);
        assertThat(articles()).isEqualTo(articlesBefore).hasSize(10);
        assertThat(images()).isZero();

        assertThat(job.run(true).written()).isTrue();

        assertThat(introductions()).hasSize(10).allMatch(i -> i.endsWith("A new park."));
        assertThat(articles()).hasSize(7).allMatch(a -> a.endsWith("New."));
        assertThat(images()).isEqualTo(1);
    }

    /** Somebody has answered {@code no} since the last run. */
    @Test
    void articleNobodyNeedsLeavesStaging() {
        place("Q1", 1, "A mill.", "More.");
        place("Q3", 1, "A home.", "More.");
        fx.article("Q3", "A home.\n\n\nMore.", fixtureRun);

        EnrichResult result = job.run(false);

        assertThat(result.checks()).allMatch(c -> c.passed());
        assertThat(rejections(result)).isEmpty();
        assertThat(articles()).containsExactly("Q1: A mill.\n\n\nMore.");
    }

    /** The whole way of a hook, from Wikipedia to the published graph. */
    @Test
    void articleIsFetchedWhenTheSentenceLeavesTheIntroduction() {
        place("Q2", 1, "A mill. " + BELL, "== History ==\nMore.");
        job.run(false);
        assertThat(graph.run(false).promoted()).isTrue();
        assertThat(hooks()).containsExactly("Q2: " + BELL);
        assertThat(articles()).isEmpty();

        article("Q2", 2, "A mill.", "== History ==\n" + BELL);
        job.run(false);
        assertThat(graph.run(false).promoted()).isTrue();

        assertThat(articles()).hasSize(1);
        assertThat(hooks()).containsExactly("Q2: " + BELL);
    }

    // --- scenario -------------------------------------------------------------------------------

    /** Raw tables are append-only and shared by all tests, so every title is new. */
    private String title(String qid) {
        return "Title " + qid + suffix;
    }

    private void place(String qid, long revision, String introduction, String body) {
        fx.place(qid, 47, -122, fixtureRun);
        article(qid, revision, introduction, body);
    }

    private void article(String qid, long revision, String introduction, String body) {
        fx.wikipediaTitle(qid, title(qid));
        WIKI.articles.put(title(qid), new Article(7, revision, qid, introduction));
        WIKI.bodies.put(title(qid), body);
    }

    /** One of five may fail without stopping the run. */
    private void fivePlaces() {
        List.of("Q11", "Q12", "Q13", "Q14", "Q15").forEach(qid -> place(qid, 1, "A park.", "More."));
    }

    // --- assertion helpers ----------------------------------------------------------------------

    /** The titles of the full articles asked for since the last call, in order, repeated attempts included. */
    private List<String> articlesAskedFor() {
        var all = SERVER.requests();
        var recent = all.subList(requestsSeen, all.size());
        requestsSeen = all.size();
        return recent.stream()
                .filter(r -> r.query().getOrDefault("prop", "").startsWith("extracts") && !r.query().containsKey("exintro"))
                .map(r -> r.query().get("titles"))
                .toList();
    }

    private List<String> introductions() {
        return texts("select qid, extract as text from staging.wikipedia_summary order by qid");
    }

    private List<String> articles() {
        return texts("select qid, full_text as text from staging.wikipedia_article order by qid");
    }

    private List<String> hooks() {
        return texts("select qid, text from curated.place_hook order by qid");
    }

    private List<String> texts(String sql) {
        return jdbc.sql(sql).query((rs, n) -> rs.getString("qid") + ": " + rs.getString("text")).list();
    }

    private int images() {
        return jdbc.sql("select count(*) from staging.item_image").query(Integer.class).single();
    }

    private List<Tuple> rejections(EnrichResult result) {
        return jdbc.sql("select source, qid, reason from ops.rejected_record where run_id = :r order by source, qid")
                .param("r", result.runId())
                .query((rs, n) -> tuple(rs.getString("source"), rs.getString("qid"), rs.getString("reason")))
                .list();
    }
}
