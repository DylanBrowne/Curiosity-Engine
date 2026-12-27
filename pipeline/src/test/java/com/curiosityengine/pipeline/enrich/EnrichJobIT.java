package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.curiosityengine.pipeline.enrich.FakeMediaWiki.Article;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.Map;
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

/**
 * End-to-end: real job, real Postgres, and {@link FakeMediaWiki} playing English Wikipedia and
 * Commons from an in-memory "wiki" that each test scripts. Raw tables are append-only and shared, so
 * every title and file name carries a per-test suffix.
 */
class EnrichJobIT extends PostgresTestBase {

    static final String WIKIPEDIA = FakeMediaWiki.WIKIPEDIA;
    static final String COMMONS = FakeMediaWiki.COMMONS;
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
    int requestsAtStart;

    /** The fixture run stands in for the ingest that staged the places; close it like a real run. */
    @AfterEach
    void finishFixtureRun() {
        runs.succeed(fixtureRun);
    }

    @BeforeEach
    void setUp() {
        fx = new StagingFixtures(jdbc);
        fx.clearAll();
        fixtureRun = runs.start("enrich-it-fixture");
        suffix = " " + UUID.randomUUID();
        WIKI.reset();
        requestsAtStart = SERVER.requests().size();
    }

    @Test
    void firstRunStoresAndStagesSummaryAndImage() {
        String title = "Needle" + suffix;
        String file = "Needle" + suffix + ".jpg";
        fx.place("Q100", 47.6, -122.3, fixtureRun);
        fx.wikipediaTitle("Q100", title);
        fx.imageFile("Q100", file);
        WIKI.articles.put(title, new Article(7, 100, "Q100", "An observation tower."));
        WIKI.files.put(file, "pd");

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(result.checks()).extracting(c -> c.name(), c -> c.passed())
                .containsExactly(tuple("summary_count_drop", true), tuple("image_count_drop", true),
                        tuple("article_count_drop", true));
        assertThat(result.counts()).isEqualTo(new RunCounts(3, 3, 3, 0, 0, 0, 0, 0, 3));
        assertThat(rawCount("raw.wikipedia_page", "title", title)).isEqualTo(1);
        assertThat(rawCount("raw.commons_file", "file_name", file)).isEqualTo(1);
        assertThat(jdbc.sql("select title, revision_id, extract, license, source_run_id from staging.wikipedia_summary where qid = 'Q100'")
                .query().singleRow())
                .containsEntry("title", title).containsEntry("revision_id", 100L)
                .containsEntry("extract", "An observation tower.").containsEntry("license", "CC-BY-SA-4.0")
                .containsEntry("source_run_id", result.runId());
        assertThat(jdbc.sql("select file_name, license_code, source_run_id from staging.item_image where qid = 'Q100'")
                .query().singleRow())
                .containsEntry("file_name", file).containsEntry("license_code", "pd")
                .containsEntry("source_run_id", result.runId());
        assertThat(run(result.runId())).containsEntry("job_name", "enrich").containsEntry("status", "SUCCEEDED")
                .containsEntry("enriched", 3).containsEntry("region_code", null);
    }

    @Test
    void unchangedRerunFetchesNoExtractsAndInsertsNothing() {
        String title = "Unchanged" + suffix;
        String file = "Unchanged" + suffix + ".jpg";
        fx.place("Q200", 1, 1, fixtureRun);
        fx.wikipediaTitle("Q200", title);
        fx.imageFile("Q200", file);
        WIKI.articles.put(title, new Article(8, 200, "Q200", "Text."));
        WIKI.files.put(file, "cc0");
        job.run(false);
        int requestsBefore = SERVER.requests().size();

        EnrichResult second = job.run(false);

        List<Request> secondRun = SERVER.requests().subList(requestsBefore, SERVER.requests().size());
        assertThat(secondRun).noneMatch(r -> r.query().getOrDefault("prop", "").startsWith("extracts"));
        // The revision check and the Commons metadata are always fetched; raw drops the duplicate.
        assertThat(second.counts()).isEqualTo(new RunCounts(3, 1, 0, 0, 0, 0, 0, 0, 0));
        assertThat(rawCount("raw.wikipedia_page", "title", title)).isEqualTo(1);
        assertThat(rawCount("raw.commons_file", "file_name", file)).isEqualTo(1);
    }

    @Test
    void bumpedRevisionRefetchesOnlyThatPage() {
        String changed = "Changed" + suffix;
        String same = "Same" + suffix;
        fx.place("Q300", 1, 1, fixtureRun);
        fx.place("Q301", 2, 2, fixtureRun);
        fx.wikipediaTitle("Q300", changed);
        fx.wikipediaTitle("Q301", same);
        WIKI.articles.put(changed, new Article(30, 300, "Q300", "Old intro."));
        WIKI.articles.put(same, new Article(31, 310, "Q301", "Stable intro."));
        EnrichResult first = job.run(false);
        WIKI.articles.put(changed, new Article(30, 301, "Q300", "New intro."));
        int requestsBefore = SERVER.requests().size();

        EnrichResult second = job.run(false);

        List<String> extractTitles = SERVER.requests().subList(requestsBefore, SERVER.requests().size()).stream()
                .filter(r -> r.query().getOrDefault("prop", "").startsWith("extracts"))
                .map(r -> r.query().get("titles"))
                .toList();
        assertThat(extractTitles).containsExactly(changed, changed); // introduction and full article
        assertThat(second.counts()).isEqualTo(new RunCounts(4, 2, 2, 0, 0, 0, 0, 0, 2));
        assertThat(summary("Q300")).containsEntry("extract", "New intro.").containsEntry("revision_id", 301L)
                .containsEntry("source_run_id", second.runId());
        assertThat(summary("Q301")).containsEntry("source_run_id", first.runId());
    }

    @Test
    void sitelinkMismatchAndDisallowedLicenseRejectedWithSource() {
        String title = "Mismatch" + suffix;
        String file = "Mismatch" + suffix + ".jpg";
        fx.place("Q400", 1, 1, fixtureRun);
        fx.wikipediaTitle("Q400", title);
        fx.imageFile("Q400", file);
        WIKI.articles.put(title, new Article(40, 400, "Q400", "Fine at first."));
        WIKI.files.put(file, "pd");
        job.run(false);
        assertThat(staged.summaryCount()).isEqualTo(1);
        assertThat(staged.imageCount()).isEqualTo(1);
        // Upstream changes: the article now belongs to another item, the file is relicensed.
        WIKI.articles.put(title, new Article(40, 401, "Q999", "Now about something else."));
        WIKI.files.put(file, "cc-by-nc-2.0");

        // 1 -> 0 rows per source trips the drop guard (EnrichJobDropGuardIT); accept it to test the rejections.
        EnrichResult result = job.run(true);

        assertThat(result.counts().rejected()).isEqualTo(2);
        assertThat(jdbc.sql("select source, qid, reason from ops.rejected_record where run_id = :r order by source")
                .param("r", result.runId())
                .query((rs, n) -> tuple(rs.getString("source"), rs.getString("qid"), rs.getString("reason")))
                .list())
                .containsExactly(
                        tuple("commons", "Q400", "commons: license not allowed (cc-by-nc-2.0)"),
                        tuple("wikipedia", "Q400", "wikipedia: sitelink mismatch"));
        assertThat(staged.summaryCount()).isZero();
        assertThat(staged.imageCount()).isZero();
    }

    @Test
    void partialBatchStoresPresentAndRejectsMissing() {
        String present = "Present" + suffix;
        String gone = "Gone" + suffix;
        String file = "Present" + suffix + ".jpg";
        String missingFile = "Missing" + suffix + ".jpg";
        fx.place("Q500", 1, 1, fixtureRun);
        fx.place("Q501", 2, 2, fixtureRun);
        fx.place("Q502", 3, 3, fixtureRun);
        fx.wikipediaTitle("Q500", present);
        fx.wikipediaTitle("Q501", gone);
        fx.imageFile("Q500", file);
        fx.imageFile("Q502", missingFile);
        WIKI.articles.put(present, new Article(50, 500, "Q500", "Here."));
        WIKI.files.put(file, "cc-by-sa-3.0-de");
        // A summary left by an earlier run for the page that has since disappeared.
        staged.upsertSummary("Q501", new WikipediaSummary(gone, 51, 1, "Stale.", "https://x", "CC-BY-SA-4.0"), fixtureRun);

        EnrichResult result = job.run(false);

        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED");
        assertThat(result.counts()).isEqualTo(new RunCounts(5, 4, 4, 0, 2, 1, 0, 0, 3));
        assertThat(requestsSinceStart().stream()
                .filter(r -> r.query().getOrDefault("prop", "").startsWith("extracts"))
                .map(r -> r.query().get("titles")))
                .containsExactly(present, present); // introduction and full article
        assertThat(summary("Q500")).containsEntry("extract", "Here.");
        assertThat(jdbc.sql("select qid from staging.wikipedia_summary").query(String.class).list()).containsExactly("Q500");
        assertThat(jdbc.sql("select qid from staging.item_image").query(String.class).list()).containsExactly("Q500");
        assertThat(jdbc.sql("select source, qid, reason from ops.rejected_record where run_id = :r order by source")
                .param("r", result.runId())
                .query((rs, n) -> tuple(rs.getString("source"), rs.getString("qid"), rs.getString("reason")))
                .list())
                .containsExactly(
                        tuple("commons", "Q502", "commons: file missing"),
                        tuple("wikipedia", "Q501", "wikipedia: page missing"));
    }

    @Test
    void sharedFileStagesBothItems() {
        String file = "Shared" + suffix + ".jpg";
        fx.place("Q600", 1, 1, fixtureRun);
        fx.place("Q601", 2, 2, fixtureRun);
        fx.imageFile("Q600", file);
        fx.imageFile("Q601", file);
        WIKI.files.put(file, "cc-by-4.0");

        EnrichResult result = job.run(false);

        assertThat(requestsSinceStart()).filteredOn(r -> r.path().equals(COMMONS)).singleElement()
                .satisfies(r -> assertThat(r.query().get("titles")).isEqualTo("File:" + file));
        assertThat(rawCount("raw.commons_file", "file_name", file)).isEqualTo(1);
        assertThat(result.counts()).isEqualTo(new RunCounts(2, 1, 1, 0, 0, 0, 0, 0, 2));
        assertThat(jdbc.sql("select qid from staging.item_image where file_name = :f order by qid")
                .param("f", file).query(String.class).list())
                .containsExactly("Q600", "Q601");
    }

    @Test
    void removedSitelinkDropsSummaryOnNextRun() {
        String title = "Removed" + suffix;
        String file = "Kept" + suffix + ".jpg";
        fx.place("Q700", 1, 1, fixtureRun);
        fx.wikipediaTitle("Q700", title);
        fx.imageFile("Q700", file);
        WIKI.articles.put(title, new Article(70, 700, "Q700", "Soon gone."));
        WIKI.files.put(file, "pd");
        job.run(false);
        assertThat(staged.summaryCount()).isEqualTo(1);
        fx.wikipediaTitle("Q700", null);

        // 1 -> 0 summaries trips the drop guard (EnrichJobDropGuardIT); accept it to test the removal.
        EnrichResult result = job.run(true);

        assertThat(staged.summaryCount()).isZero();
        assertThat(staged.imageCount()).isEqualTo(1);
        assertThat(result.counts().discovered()).isEqualTo(1);
        assertThat(result.counts().rejected()).isZero();
    }

    @Test
    void upstream503FailsRunAndKeepsPreviousStaging() {
        String title = "Outage" + suffix;
        String file = "Outage" + suffix + ".jpg";
        fx.place("Q800", 1, 1, fixtureRun);
        fx.wikipediaTitle("Q800", title);
        fx.imageFile("Q800", file);
        WIKI.articles.put(title, new Article(80, 800, "Q800", "Before the outage."));
        WIKI.files.put(file, "pd");
        job.run(false);
        List<Map<String, Object>> summariesBefore = jdbc.sql("select * from staging.wikipedia_summary order by qid").query().listOfRows();
        List<Map<String, Object>> imagesBefore = jdbc.sql("select * from staging.item_image order by qid").query().listOfRows();
        long lastRunBefore = latestEnrichRunId();
        WIKI.down.set(true);

        assertThatThrownBy(() -> job.run(false)).isInstanceOf(UpstreamException.class);

        long failedRun = latestEnrichRunId();
        assertThat(failedRun).isGreaterThan(lastRunBefore);
        Map<String, Object> failed = run(failedRun);
        assertThat(failed).containsEntry("status", "FAILED").containsEntry("enriched", 0);
        assertThat((String) failed.get("error_message")).contains("503");
        assertThat(jdbc.sql("select * from staging.wikipedia_summary order by qid").query().listOfRows())
                .isEqualTo(summariesBefore);
        assertThat(jdbc.sql("select * from staging.item_image order by qid").query().listOfRows())
                .isEqualTo(imagesBefore);
    }

    @Test
    void deletedFileDropsImageOnNextRun() {
        String file = "Deleted" + suffix + ".jpg";
        fx.place("Q900", 1, 1, fixtureRun);
        fx.imageFile("Q900", file);
        WIKI.files.put(file, "pd");
        job.run(false);
        assertThat(staged.imageCount()).isEqualTo(1);
        // Commons deletes the file; its missing page has no lastrevid, unlike the stored present one.
        WIKI.files.remove(file);

        // 1 -> 0 images trips the drop guard (EnrichJobDropGuardIT); accept it to test the deletion.
        EnrichResult result = job.run(true);

        assertThat(jdbc.sql("select count(*) from staging.item_image where qid = 'Q900'").query(Integer.class).single())
                .isZero();
        assertThat(rejections(result.runId())).containsExactly(tuple("commons", "Q900", "commons: file missing"));
        // Raw still records what this run received: the missing page.
        assertThat(rawCount("raw.commons_file", "file_name", file)).isEqualTo(2);
    }

    @Test
    void pageVanishedBetweenCheckAndFetchIsRejectedNotParsedFromOlderRow() {
        String title = "Vanishing" + suffix;
        fx.place("Q910", 1, 1, fixtureRun);
        fx.wikipediaTitle("Q910", title);
        WIKI.articles.put(title, new Article(91, 910, "Q910", "Here for now."));
        job.run(false);
        assertThat(staged.summaryCount()).isEqualTo(1);
        // A new revision is seen by the check, then the page is deleted before the extracts request.
        WIKI.articles.put(title, new Article(91, 911, "Q910", "Never fetched."));
        WIKI.vanished.add(title);

        // 1 -> 0 summaries trips the drop guard; accept it to test the rejection.
        EnrichResult result = job.run(true);

        assertThat(staged.summaryCount()).isZero();
        assertThat(rejections(result.runId())).containsExactly(tuple("wikipedia", "Q910", "wikipedia: page missing"));
    }

    // --- assertions helpers ---------------------------------------------------------------------

    /** The fake's request log is shared by all tests; this is the part recorded by the current one. */
    private List<Request> requestsSinceStart() {
        List<Request> all = SERVER.requests();
        return all.subList(requestsAtStart, all.size());
    }

    private List<Tuple> rejections(long runId) {
        return jdbc.sql("select source, qid, reason from ops.rejected_record where run_id = :r order by source")
                .param("r", runId)
                .query((rs, n) -> tuple(rs.getString("source"), rs.getString("qid"), rs.getString("reason")))
                .list();
    }

    private Map<String, Object> summary(String qid) {
        return jdbc.sql("select * from staging.wikipedia_summary where qid = :q").param("q", qid).query().singleRow();
    }

    private Map<String, Object> run(long runId) {
        return jdbc.sql("select * from ops.pipeline_runs where id = :id").param("id", runId).query().singleRow();
    }

    private long latestEnrichRunId() {
        return jdbc.sql("select max(id) from ops.pipeline_runs where job_name = 'enrich'").query(Long.class).single();
    }

    private int rawCount(String table, String column, String key) {
        // table and column are test constants, never user input
        return jdbc.sql("select count(*) from %s where %s = :k".formatted(table, column))
                .param("k", key).query(Integer.class).single();
    }
}
