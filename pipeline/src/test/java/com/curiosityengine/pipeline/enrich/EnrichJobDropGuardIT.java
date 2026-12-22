package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The enrich drop guard end to end (spec §5, Dylan's drop-guard requirements 1–5). Each test first
 * runs a successful enrichment of {@value #PAGES} articles, then bumps the revision of some of them
 * to a blank extract, so the second run re-fetches them and parses them as
 * {@code wikipedia: empty extract}. Unless a test adds images, there are no image targets: the image
 * check sees 0 current and 0 next, and passes as a first run. Image tests relicense files to a
 * license off the allow-list, which gives them a new payload that parses as a rejection.
 */
class EnrichJobDropGuardIT extends PostgresTestBase {

    static final String WIKIPEDIA = "/wikipedia/api.php";
    static final String COMMONS = "/commons/api.php";
    static final int PAGES = 10;
    static final FakeWikidataServer SERVER = new FakeWikidataServer();
    static final ObjectMapper JSON = JsonMapper.builder().build();

    record Article(long pageId, long revision, String qid, String extract) {}

    static final Map<String, Article> ARTICLES = new ConcurrentHashMap<>();
    /** Commons files by name, valued by their License code. */
    static final Map<String, String> FILES = new ConcurrentHashMap<>();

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

    @BeforeEach
    void setUp() {
        fx = new StagingFixtures(jdbc);
        fx.clearAll();
        fixtureRun = runs.start("enrich-drop-guard-it-fixture");
        suffix = " " + UUID.randomUUID();
        ARTICLES.clear();
        FILES.clear();
        SERVER.on(WIKIPEDIA, EnrichJobDropGuardIT::wikipedia);
        SERVER.on(COMMONS, EnrichJobDropGuardIT::commons);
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
                .containsEntry("discovered", PAGES).containsEntry("fetched", 3).containsEntry("raw_inserted", 3)
                .containsEntry("rejected", 3).containsEntry("enriched", 0);
        assertThat((String) run.get("error_message")).startsWith("summary_count_drop: 7 of 10 (70%) < 80%");
        assertThat((String) run.get("error_message")).doesNotContain("image_count_drop");
        assertThat(result.counts().enriched()).isZero();
        assertThat(result.counts().rejected()).isEqualTo(3);
        assertThat(checks(result.runId())).containsExactly(
                tuple("image_count_drop", "BLOCKING", true, "current=0 next=0 min=0"),
                tuple("summary_count_drop", "BLOCKING", false, "current=10 next=7 min=8"));
        assertThat(result.checks()).extracting(c -> c.name(), c -> c.passed())
                .containsExactly(tuple("summary_count_drop", false), tuple("image_count_drop", true));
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
        IntStream.rangeClosed(1, 3).forEach(i -> ARTICLES.put(title(i), new Article(i, 2000 + i, "Q" + i, "")));
        assertThat(staged.summaryCount()).isZero();

        EnrichResult result = job.run(false);

        assertThat(result.written()).isTrue();
        assertThat(run(result.runId())).containsEntry("status", "SUCCEEDED");
        assertThat(stagedQids()).hasSize(7);
        assertThat(checks(result.runId())).containsExactly(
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
        assertThat(run).containsEntry("status", "FAILED").containsEntry("discovered", 2 * PAGES)
                .containsEntry("rejected", 3).containsEntry("enriched", 0)
                .containsEntry("error_message", "image_count_drop: 7 of 10 (70%) < 80%");
        assertThat(checks(result.runId())).containsExactly(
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
        assertThat(checks(result.runId())).extracting(t -> t.toList().get(2)).containsExactly(false, false);
        assertThat(summaries()).isEqualTo(summariesBefore);
        assertThat(images()).isEqualTo(imagesBefore);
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
            ARTICLES.put(title(i), new Article(i, 1000 + i, qid, "Intro " + i + "."));
        }
    }

    private String file(int i) {
        return "Guarded " + i + suffix + ".jpg";
    }

    /** Gives every article's item an image under an allowed license. */
    private void addImages() {
        for (int i = 1; i <= PAGES; i++) {
            fx.imageFile("Q" + i, file(i));
            FILES.put(file(i), "pd");
        }
    }

    /** Upstream relicenses the files of Q1..Qn to a license off the allow-list. */
    private void disallowLicenses(int n) {
        for (int i = 1; i <= n; i++) {
            FILES.put(file(i), "cc-by-nc-2.0");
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
            ARTICLES.put(title(i), new Article(i, 2000 + i, "Q" + i, ""));
        }
    }

    // --- fake Wikipedia -------------------------------------------------------------------------

    private static Response wikipedia(Request request) {
        boolean extracts = request.query().get("prop").startsWith("extracts");
        ObjectNode root = JSON.createObjectNode().put("batchcomplete", true);
        ArrayNode pages = root.putObject("query").putArray("pages");
        for (String title : request.query().get("titles").split("\\|")) {
            Article article = ARTICLES.get(title);
            ObjectNode page = pages.addObject();
            if (article == null) {
                page.put("ns", 0).put("title", title).put("missing", true);
                continue;
            }
            page.put("pageid", article.pageId()).put("ns", 0).put("title", title);
            page.put("lastrevid", article.revision());
            if (extracts) {
                page.put("extract", article.extract());
                page.putObject("pageprops").put("wikibase_item", article.qid());
            }
        }
        return Response.ok(JSON.writeValueAsString(root));
    }

    private static Response commons(Request request) {
        ObjectNode root = JSON.createObjectNode().put("batchcomplete", true);
        ArrayNode pages = root.putObject("query").putArray("pages");
        for (String title : request.query().get("titles").split("\\|")) {
            String license = FILES.get(title.substring("File:".length()));
            ObjectNode page = pages.addObject().put("ns", 6).put("title", title);
            if (license == null) {
                page.put("missing", true);
                continue;
            }
            String path = title.substring("File:".length()).replace(' ', '_');
            ObjectNode info = page.putArray("imageinfo").addObject()
                    .put("thumburl", "https://upload.example/thumb/" + path)
                    .put("url", "https://upload.example/" + path)
                    .put("descriptionurl", "https://commons.example/wiki/File:" + path);
            ObjectNode meta = info.putObject("extmetadata");
            meta.putObject("License").put("value", license);
            meta.putObject("Artist").put("value", "A. Photographer");
            meta.putObject("AttributionRequired").put("value", license.equals("pd") ? "false" : "true");
        }
        return Response.ok(JSON.writeValueAsString(root));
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
