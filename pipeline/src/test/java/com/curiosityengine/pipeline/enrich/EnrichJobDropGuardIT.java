package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.curiosityengine.pipeline.enrich.FakeMediaWiki.Article;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.support.RunEndings;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The enrich drop guard end to end (spec §5, Dylan's drop-guard requirements 1–5). Each test first
 * runs a successful enrichment of {@value #PAGES} articles, then bumps the revision of some of them
 * to a blank extract, so the second run re-fetches them and parses them as
 * {@code wikipedia: empty extract}. Unless a test adds images, there are no image targets: the image
 * check sees 0 current and 0 next, and passes as a first run. Image tests relicense files to a
 * license off the allow-list, which gives them a new payload that parses as a rejection.
 */
@ExtendWith(OutputCaptureExtension.class)
class EnrichJobDropGuardIT extends PostgresTestBase {

    static final String WIKIPEDIA = FakeMediaWiki.WIKIPEDIA;
    static final String COMMONS = FakeMediaWiki.COMMONS;
    static final int PAGES = 10;
    static final FakeWikidataServer SERVER = new FakeWikidataServer();
    static final FakeMediaWiki WIKI = new FakeMediaWiki(SERVER);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.wikipedia.api-url", () -> SERVER.uri(WIKIPEDIA).toString());
        registry.add("curiosity.commons.api-url", () -> SERVER.uri(COMMONS).toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
    }

    @AfterAll
    static void stopServer() {
        SERVER.close();
    }

    @Autowired EnrichJob job;
    @Autowired PipelineRunRepository runs;
    @Autowired StagedEnrichmentRepository staged;
    @Autowired JdbcClient jdbc;

    StagingFixtures fx;
    long fixtureRun;
    String suffix;

    /** The fixture run stands in for the ingest that staged the places; close it like a real run. */
    @AfterEach
    void finishFixtureRun() {
        runs.succeed(fixtureRun);
    }

    @BeforeEach
    void setUp() {
        fx = new StagingFixtures(jdbc);
        fx.clearAll();
        fixtureRun = runs.start("enrich-drop-guard-it-fixture");
        suffix = " " + UUID.randomUUID();
        WIKI.reset();
    }

    @Test
    void below80PercentFailsAndPreservesStaging() {
        EnrichResult seed = seedTenSummaries();
        List<Map<String, Object>> summariesBefore = summaries();
        List<Map<String, Object>> imagesBefore = images();
        blankExtracts(3);

        EnrichResult result = job.run(false);

        assertThat(result.written()).isFalse();
        Map<String, Object> run = run(result.runId());
        assertThat(run).containsEntry("job_name", "enrich").containsEntry("status", "FAILED")
                .containsEntry("discovered", PAGES + 7).containsEntry("fetched", 3).containsEntry("raw_inserted", 3)
                .containsEntry("rejected", 3).containsEntry("enriched", 0);
        assertThat((String) run.get("error_message")).startsWith("summary_count_drop: 7 of 10 (70%) < 80%");
        assertThat((String) run.get("error_message")).doesNotContain("image_count_drop");
        assertThat(result.counts().enriched()).isZero();
        assertThat(result.counts().rejected()).isEqualTo(3);
        assertThat(checks(result.runId())).containsExactly(
                tuple("article_count_drop", "BLOCKING", true, "current=7 next=7 min=6"),
                tuple("image_count_drop", "BLOCKING", true, "current=0 next=0 min=0"),
                tuple("summary_count_drop", "BLOCKING", false, "current=10 next=7 min=8"));
        assertThat(result.checks()).extracting(c -> c.name(), c -> c.passed())
                .containsExactly(tuple("summary_count_drop", false), tuple("image_count_drop", true),
                        tuple("article_count_drop", true));
        assertThat(rejections(result.runId())).containsExactly(
                tuple("wikipedia", "Q1", "wikipedia: empty extract"),
                tuple("wikipedia", "Q2", "wikipedia: empty extract"),
                tuple("wikipedia", "Q3", "wikipedia: empty extract"));
        // Requirement 2: every row unchanged, including the three that would have been deleted.
        assertThat(summaries()).isEqualTo(summariesBefore).hasSize(PAGES)
                .allSatisfy(row -> assertThat(row).containsEntry("source_run_id", seed.runId()));
        assertThat(images()).isEqualTo(imagesBefore);
        // Raw keeps what it fetched, so the next run does not re-fetch it.
        assertThat(jdbc.sql("select count(*) from raw.wikipedia_page where title = :t")
                .param("t", title(1)).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void exactly80PercentPasses() {
        seedTenSummaries();
        blankExtracts(2);

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED").containsEntry("rejected", 2);
        assertThat(stagedQids()).hasSize(8).doesNotContain("Q1", "Q2");
        assertThat(checks(result.runId())).contains(
                tuple("summary_count_drop", "BLOCKING", true, "current=10 next=8 min=8"));
    }

    @Test
    void above80PercentPasses() {
        seedTenSummaries();
        blankExtracts(1);

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED");
        assertThat(stagedQids()).hasSize(9).doesNotContain("Q1");
        assertThat(checks(result.runId())).contains(
                tuple("summary_count_drop", "BLOCKING", true, "current=10 next=9 min=8"));
    }

    @Test
    void firstRunPassesWithEmptyStaging() {
        createArticles();
        IntStream.rangeClosed(1, 3).forEach(i -> WIKI.articles.put(title(i), new Article(i, 2000 + i, "Q" + i, "")));
        assertThat(staged.summaryCount()).isZero();

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED");
        assertThat(stagedQids()).hasSize(7);
        assertThat(checks(result.runId())).containsExactly(
                tuple("article_count_drop", "BLOCKING", true, "current=7 next=7 min=6"),
                tuple("image_count_drop", "BLOCKING", true, "current=0 next=0 min=0"),
                tuple("summary_count_drop", "BLOCKING", true, "current=0 next=7 min=0"));
    }

    @Test
    void acceptDropWritesSmallerSet() {
        seedTenSummaries();
        blankExtracts(3);

        EnrichResult result = job.run(true);

        assertThat(result.written()).isTrue();
        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED").containsEntry("enriched", 0)
                .containsEntry("rejected", 3).containsEntry("error_message", null);
        assertThat(stagedQids()).hasSize(7).doesNotContain("Q1", "Q2", "Q3");
        assertThat(checks(result.runId())).contains(tuple("summary_count_drop", "BLOCKING", true,
                "current=10 next=7 min=8; overridden by --accept-drop"));
    }

    @Test
    void imageDropBelow80PercentFailsAndPreservesImageStaging() {
        createArticles();
        addImages();
        EnrichResult seed = job.run(false);
        assertThat(staged.imageCount()).isEqualTo(PAGES);
        List<Map<String, Object>> summariesBefore = summaries();
        List<Map<String, Object>> imagesBefore = images();
        disallowLicenses(3);

        EnrichResult result = job.run(false);

        assertThat(result.written()).isFalse();
        Map<String, Object> run = run(result.runId());
        assertThat(run).containsEntry("status", "FAILED").containsEntry("discovered", 3 * PAGES)
                .containsEntry("rejected", 3).containsEntry("enriched", 0)
                .containsEntry("error_message", "image_count_drop: 7 of 10 (70%) < 80%");
        assertThat(checks(result.runId())).containsExactly(
                tuple("article_count_drop", "BLOCKING", true, "current=10 next=10 min=8"),
                tuple("image_count_drop", "BLOCKING", false, "current=10 next=7 min=8"),
                tuple("summary_count_drop", "BLOCKING", true, "current=10 next=10 min=8"));
        assertThat(rejections(result.runId())).containsExactly(
                tuple("commons", "Q1", "commons: license not allowed (cc-by-nc-2.0)"),
                tuple("commons", "Q2", "commons: license not allowed (cc-by-nc-2.0)"),
                tuple("commons", "Q3", "commons: license not allowed (cc-by-nc-2.0)"));
        assertThat(images()).isEqualTo(imagesBefore).hasSize(PAGES)
                .allSatisfy(row -> assertThat(row).containsEntry("source_run_id", seed.runId()));
        assertThat(summaries()).isEqualTo(summariesBefore);
    }

    @Test
    void bothDropsFailAndAreNamedInTheErrorMessage() {
        createArticles();
        addImages();
        job.run(false);
        List<Map<String, Object>> summariesBefore = summaries();
        List<Map<String, Object>> imagesBefore = images();
        blankExtracts(3);
        disallowLicenses(3);

        EnrichResult result = job.run(false);

        assertThat(result.written()).isFalse();
        assertThat(run(result.runId())).containsEntry("status", "FAILED").containsEntry("rejected", 6)
                .containsEntry("enriched", 0)
                .containsEntry("error_message",
                        "summary_count_drop: 7 of 10 (70%) < 80%; image_count_drop: 7 of 10 (70%) < 80%");
        assertThat(checks(result.runId())).extracting(t -> t.toList().get(2)).containsExactly(true, false, false);
        assertThat(summaries()).isEqualTo(summariesBefore);
        assertThat(images()).isEqualTo(imagesBefore);
    }

    @Test
    void logsHowEachRunEnded(CapturedOutput output) {
        EnrichResult seed = seedTenSummaries();
        blankExtracts(3);

        EnrichResult stopped = job.run(false);

        assertThat(RunEndings.of(EnrichJob.class, output)).containsExactly(
                "INFO Run " + seed.runId() + " succeeded: " + seed.counts(),
                "ERROR Run " + stopped.runId() + " stopped by the drop guard, staging left unchanged: "
                        + "summary_count_drop: 7 of 10 (70%) < 80%");
    }

    // --- scenario -------------------------------------------------------------------------------

    private String title(int i) {
        return "Guarded " + i + suffix;
    }

    private void createArticles() {
        for (int i = 1; i <= PAGES; i++) {
            String qid = "Q" + i;
            fx.place(qid, i, i, fixtureRun);
            fx.wikipediaTitle(qid, title(i));
            WIKI.articles.put(title(i), new Article(i, 1000 + i, qid, "Intro " + i + "."));
        }
    }

    private String file(int i) {
        return "Guarded " + i + suffix + ".jpg";
    }

    /** Gives every article's item an image under an allowed license. */
    private void addImages() {
        for (int i = 1; i <= PAGES; i++) {
            fx.imageFile("Q" + i, file(i));
            WIKI.files.put(file(i), "pd");
        }
    }

    /** Upstream relicenses the files of Q1..Qn to a license off the allow-list. */
    private void disallowLicenses(int n) {
        for (int i = 1; i <= n; i++) {
            WIKI.files.put(file(i), "cc-by-nc-2.0");
        }
    }

    /** A previous successful run that stages {@value #PAGES} summaries. */
    private EnrichResult seedTenSummaries() {
        createArticles();
        EnrichResult seed = job.run(false);
        assertThat(seed.written()).isTrue();
        assertThat(staged.summaryCount()).isEqualTo(PAGES);
        return seed;
    }

    /** Upstream edits pages Q1..Qn to a blank intro, under a new revision so they are re-fetched. */
    private void blankExtracts(int n) {
        for (int i = 1; i <= n; i++) {
            WIKI.articles.put(title(i), new Article(i, 2000 + i, "Q" + i, ""));
        }
    }

    // --- assertion helpers ----------------------------------------------------------------------

    private List<Map<String, Object>> summaries() {
        return jdbc.sql("select * from staging.wikipedia_summary order by qid").query().listOfRows();
    }

    private List<Map<String, Object>> images() {
        return jdbc.sql("select * from staging.item_image order by qid").query().listOfRows();
    }

    private List<String> stagedQids() {
        return jdbc.sql("select qid from staging.wikipedia_summary order by qid").query(String.class).list();
    }

    private Map<String, Object> run(long runId) {
        return jdbc.sql("select * from ops.pipeline_runs where id = :id").param("id", runId).query().singleRow();
    }

    private List<Tuple> checks(long runId) {
        return jdbc.sql("""
                select check_name, severity, passed, detail from ops.quality_check_result
                where run_id = :r order by check_name""")
                .param("r", runId)
                .query((rs, n) -> tuple(rs.getString("check_name"), rs.getString("severity"),
                        rs.getBoolean("passed"), rs.getString("detail")))
                .list();
    }

    private List<Tuple> rejections(long runId) {
        return jdbc.sql("select source, qid, reason from ops.rejected_record where run_id = :r order by qid")
                .param("r", runId)
                .query((rs, n) -> tuple(rs.getString("source"), rs.getString("qid"), rs.getString("reason")))
                .list();
    }
}
