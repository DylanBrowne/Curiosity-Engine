package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.support.RunEndings;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.DigestUtils;
import org.springframework.util.FileSystemUtils;

/**
 * End to end: real job, real Postgres, a fake download server, and {@link FakeExtractFilter} in place of
 * osmium. An "extract" is a text file with the snapshot time and the features in it. All of them are
 * invented. The three spies do what the real beans do unless a test makes one fail.
 */
@ExtendWith(OutputCaptureExtension.class)
class EnrichOsmJobIT extends PostgresTestBase {

    private static final String REGION = "it-osm";
    private static final String REGION_WITHOUT_URL = "it-osm-no-url";
    private static final String OTHER_REGION = "it-osm-other";
    private static final String LATEST = "/us/washington-latest.osm.pbf";

    /** Every test place is here, inside {@link #BLOCK}. */
    private static final double LATITUDE = 47.605;
    private static final double LONGITUDE = -122.305;
    private static final String HERE = "{\"type\":\"Point\",\"coordinates\":[-122.305,47.605]}";
    private static final String FAR_AWAY = "{\"type\":\"Point\",\"coordinates\":[-121.0,47.605]}";
    private static final String BLOCK =
            area("[-122.31,47.6],[-122.3,47.6],[-122.3,47.61],[-122.31,47.61],[-122.31,47.6]");
    private static final String MOVED_BLOCK =
            area("[-122.3101,47.6],[-122.3,47.6],[-122.3,47.61],[-122.31,47.61],[-122.3101,47.6]");
    private static final String CROSSING_ITSELF =
            area("[-122.31,47.6],[-122.3,47.61],[-122.3,47.6],[-122.31,47.61],[-122.31,47.6]");
    private static final String CROSSING_ITSELF_FAR_AWAY =
            area("[-121.01,47.6],[-121.0,47.61],[-121.0,47.6],[-121.01,47.61],[-121.01,47.6]");

    private static final FakeWikidataServer SERVER = new FakeWikidataServer();
    private static final FakeExtractFilter FILTER = new FakeExtractFilter();

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        for (String code : List.of(REGION, REGION_WITHOUT_URL)) {
            registry.add("curiosity.regions." + code + ".display-name", () -> code);
            registry.add("curiosity.regions." + code + ".bounds.south", () -> "47");
            registry.add("curiosity.regions." + code + ".bounds.west", () -> "-123");
            registry.add("curiosity.regions." + code + ".bounds.north", () -> "48");
            registry.add("curiosity.regions." + code + ".bounds.east", () -> "-122");
            registry.add("curiosity.regions." + code + ".tile-degrees", () -> "1");
        }
        registry.add("curiosity.regions." + REGION + ".osm-extract-url", () -> SERVER.uri(LATEST).toString());
        // Every test place is labeled "Label <QID>", so this is a word that does not tell them apart.
        registry.add("curiosity.regions." + REGION + ".common-name-words", () -> "label");
        registry.add("curiosity.osm.cache-dir", () -> cacheDir().toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
    }

    @AfterAll
    static void stopServer() {
        SERVER.close();
    }

    @TestBean(enforceOverride = true)
    ExtractFilter extractFilter;

    static ExtractFilter extractFilter() {
        return FILTER;
    }

    @MockitoSpyBean PipelineRunRepository runs;
    @MockitoSpyBean QualityCheckRepository qualityChecks;
    @MockitoSpyBean VisitChecker visitChecker;
    @Autowired EnrichOsmJob job;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long fixtureRun;
    private int requestsAtStart;

    @BeforeEach
    void setUp() throws IOException {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        // The raw tables are only ever added to, so forget what earlier tests of this class stored.
        jdbc.sql("""
                delete from raw.osm_feature f using raw.osm_extract e
                where e.id = f.extract_id and e.region_code in (:regions)""")
                .param("regions", List.of(REGION, OTHER_REGION)).update();
        jdbc.sql("delete from raw.osm_extract where region_code in (:regions)")
                .param("regions", List.of(REGION, OTHER_REGION)).update();
        fixtureRun = runs.start("enrich-osm-it-fixture"); // stands in for the ingest that staged the places
        runs.succeed(fixtureRun);
        FileSystemUtils.deleteRecursively(cacheDir());
        requestsAtStart = SERVER.requests().size();
    }

    @AfterEach
    void resetFilter() throws IOException {
        FILTER.reset();
    }

    // --- a run that works ------------------------------------------------------------------------

    @Test
    void linksInBothDirectionsAndStagesTheResult(CapturedOutput output) {
        place("Q8801", "w8801"); // both sides name the library, and OpenStreetMap tags its statue too
        place("Q8802", "r8802"); // only Wikidata names the stream, which has no shape
        place("Q8803", "w8893"); // the claimed way is gone, and the tagged node is far away
        place("Q8804", "w8804"); // the claimed way names another item
        place("Q8805");
        place("Q8806");
        publish("261221",
                feature("w8801", 3, BLOCK, "wikidata", "Q8801", "name", "Invented Library"),
                feature("n8801", 1, HERE, "wikidata", "Q8801", "name", "Invented Statue"),
                feature("n8803", 1, FAR_AWAY, "wikidata", "Q8803"),
                feature("w8804", 1, BLOCK, "wikidata", "Q8899"),
                feature("n8898", 1, HERE, "wikidata", "Q8898"), // of no place of ours
                "r8802 v2 dV c0 t i0 u Twaterway=stream Mw1@");

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(result.counts()).as("ten rows: five features and five links")
                .isEqualTo(new RunCounts(6, 5, 5, 0, 2, 1, 0, 0, 10));
        assertThat(result.checks()).extracting(c -> c.name() + " " + c.passed())
                .containsExactly("osm_link_count_drop true");
        assertThat(links()).containsExactly(
                "Q8801|n8801|{osm_tag}|f",
                "Q8801|w8801|{wikidata_claim,osm_tag}|t",
                "Q8802|r8802|{wikidata_claim}|t",
                "Q8803|n8803|{osm_tag}|f|too_far",
                "Q8804|w8804|{wikidata_claim}|f|id_disagreement");
        assertThat(rows("select concat_ws('|', feature_id, name, ST_GeometryType(geom)) from staging.osm_feature"))
                .containsExactlyInAnyOrder("n8801|Invented Statue|ST_Point", "w8801|Invented Library|ST_MultiPolygon",
                        "r8802", "n8803|ST_Point", "w8804|ST_MultiPolygon");
        assertThat(findings(result.runId())).containsExactly(
                "Q8803|n8803|too_far", "Q8803|w8893|claim_not_found", "Q8804|w8804|id_disagreement");
        assertThat(checks(result.runId())).containsExactly(
                "osm_link_count_drop|BLOCKING|t|current=0 next=2 min=0");
        assertThat(latestRun())
                .containsEntry("id", result.runId()).containsEntry("job_name", "enrich-osm")
                .containsEntry("status", "SUCCEEDED").containsEntry("error_message", null)
                .containsEntry("discovered", 6).containsEntry("fetched", 5).containsEntry("raw_inserted", 5)
                .containsEntry("rejected", 2).containsEntry("skipped", 1).containsEntry("enriched", 10);
        assertThat(jdbc.sql("""
                select e.source_url, e.snapshot_at = '2026-12-21T21:00:00Z' as same_time, e.run_id
                from staging.osm_extract s join raw.osm_extract e on e.id = s.extract_id
                where s.region_code = :region""").param("region", REGION).query().singleRow())
                .containsEntry("source_url", datedUrl("261221").toString())
                .containsEntry("same_time", true)
                .containsEntry("run_id", result.runId());
        assertThat(FILTER.calls()).containsExactly(new FakeExtractFilter.Call(
                cacheDir().resolve(extractName("261221")), cacheDir().resolve("run-" + result.runId()),
                List.of(FilterFiles.FEATURE_PATTERNS, FilterFiles.RELATION_PATTERNS)));
        assertThat(output).contains("3 links shown, 2 held back;"
                + " findings: {claim_not_found=1, id_disagreement=1, too_far=1}");
    }

    @Test
    void unchangedRerunDownloadsAndChangesNothing() {
        place("Q8801", "w8801");
        place("Q8803");
        publish("261221",
                feature("w8801", 3, BLOCK, "wikidata", "Q8801"), feature("n8803", 1, FAR_AWAY, "wikidata", "Q8803"));
        job.run(REGION, false);
        List<String> before = stagedOsmRows();

        EnrichResult second = job.run(REGION, false);

        assertThat(downloadsOf("261221")).as("only the first run").isEqualTo(1);
        assertThat(second.counts()).isEqualTo(new RunCounts(2, 2, 0, 0, 1, 0, 0, 0, 0));
        assertThat(stagedOsmRows()).isEqualTo(before);
        assertThat(findings(second.runId())).as("findings belong to a run").containsExactly("Q8803|n8803|too_far");
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("raw_inserted", 0)
                .containsEntry("enriched", 0);
    }

    @Test
    void movedOutlineWithSameVersionIsStored() {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK, "name", "Invented Library"));
        job.run(REGION, false);
        publish("261222", feature("w8801", 3, MOVED_BLOCK, "name", "Invented Library"));

        EnrichResult second = job.run(REGION, false);

        assertThat(second.counts().rawInserted()).isEqualTo(1);
        assertThat(second.counts().enriched()).isEqualTo(1);
        assertThat(rawGeometries("w8801")).containsExactly(BLOCK, MOVED_BLOCK);
        assertThat(rows("select ST_XMin(geom)::text from staging.osm_feature")).containsExactly("-122.3101");
    }

    @Test
    void changeAndChangeBack() {
        place("Q8801", "w8801");
        String original = feature("w8801", 3, BLOCK, "name", "Invented Library");
        publish("261221", original);
        job.run(REGION, false);
        publish("261222", feature("w8801", 3, MOVED_BLOCK, "name", "Invented Library"));
        job.run(REGION, false);
        publish("261223", original);

        EnrichResult third = job.run(REGION, false);

        assertThat(third.counts().rawInserted()).isEqualTo(1);
        assertThat(third.counts().enriched()).isEqualTo(1);
        assertThat(rawGeometries("w8801")).containsExactly(BLOCK, MOVED_BLOCK, BLOCK);
        assertThat(rows("select ST_XMin(geom)::text from staging.osm_feature")).containsExactly("-122.31");
    }

    @Test
    void featureDeletedUpstreamLosesItsLink() {
        place("Q8801", "w8801");
        String statue = feature("n8801", 1, HERE, "wikidata", "Q8801");
        publish("261221", feature("w8801", 3, BLOCK, "wikidata", "Q8801"), statue);
        job.run(REGION, false);
        publish("261222", statue);

        EnrichResult second = job.run(REGION, false);

        assertThat(links()).as("the statue is the main feature now").containsExactly("Q8801|n8801|{osm_tag}|t");
        assertThat(rows("select feature_id from staging.osm_feature")).containsExactly("n8801");
        assertThat(second.counts()).isEqualTo(new RunCounts(1, 1, 0, 0, 0, 1, 0, 0, 1));
        assertThat(findings(second.runId())).containsExactly("Q8801|w8801|claim_not_found");
        assertThat(rawGeometries("w8801")).as("raw keeps its history").containsExactly(BLOCK);
    }

    @Test
    void outlineThatCrossesItselfIsStagedWithoutAShape(CapturedOutput output) {
        place("Q8801", "n8801");
        publish("261221",
                feature("w8801", 3, CROSSING_ITSELF, "wikidata", "Q8801", "name", "Invented Crossing"),
                feature("n8801", 1, HERE, "wikidata", "Q8801"));

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED");
        assertThat(rows("select concat_ws('|', feature_id, name, ST_GeometryType(geom)) from staging.osm_feature"))
                .containsExactlyInAnyOrder("w8801|Invented Crossing", "n8801|ST_Point");
        assertThat(links()).as("without its outline the way is not preferred")
                .containsExactly("Q8801|n8801|{wikidata_claim,osm_tag}|t", "Q8801|w8801|{osm_tag}|f");
        assertThat(jdbc.sql("select distance_m from staging.osm_link where feature_id = 'w8801'")
                .query(Double.class).single()).as("the outline crosses itself where the place is").isLessThan(1);
        assertThat(rawGeometries("w8801")).containsExactly(CROSSING_ITSELF);
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains("[w8801]")))
                .hasSize(1);
    }

    @Test
    void farAwayOutlineThatCrossesItselfIsHeldBack() {
        place("Q8801");
        publish("261221", feature("w8801", 3, CROSSING_ITSELF_FAR_AWAY, "wikidata", "Q8801"));

        EnrichResult result = job.run(REGION, false);

        assertThat(links()).as("not shown").containsExactly("Q8801|w8801|{osm_tag}|f|too_far");
        assertThat(findings(result.runId())).containsExactly("Q8801|w8801|too_far");
        assertThat(result.counts()).isEqualTo(new RunCounts(1, 1, 1, 0, 1, 0, 0, 0, 2));
        assertThat(rows("""
                select concat_ws('|', f.geom is null, l.distance_m > 90000)
                from staging.osm_link l join staging.osm_feature f on f.feature_id = l.feature_id"""))
                .as("no shape, but a distance").containsExactly("t|t");
    }

    @Test
    void placesWithoutAnyClaimAreLinkedByTagAndWarnedAbout(CapturedOutput output) {
        place("Q8801");
        publish("261221", feature("n8801", 1, HERE, "wikidata", "Q8801"));

        assertThat(job.run(REGION, false).written()).isTrue();

        assertThat(links()).containsExactly("Q8801|n8801|{osm_tag}|t");
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains("run ingest")))
                .hasSize(1);
    }

    @Test
    void placesTableIsNotChanged() {
        place("Q8801", "w8801");
        place("Q8802");
        String everyPlace = """
                select p::text from staging.place p union all select c::text from staging.place_osm_claim c
                order by 1""";
        List<String> before = rows(everyPlace);
        publish("261221", feature("w8801", 3, MOVED_BLOCK, "wikidata", "Q8801; Q8802", "name", "Another Name",
                "website", "https://example.org/", "opening_hours", "24/7", "wikipedia", "en:Another Name"));

        assertThat(job.run(REGION, false).counts().enriched()).isEqualTo(3);

        assertThat(rows(everyPlace)).isEqualTo(before).hasSize(3);
    }

    @Test
    void nameMismatchIsAFindingAndHidden(CapturedOutput output) {
        place("Q8801", "n8801");
        place("Q8802", "n8802");
        staging.wikipediaTitle("Q8802", "Invented Bakery (Nowhere)");
        publish("261221",
                feature("n8801", 1, HERE, "wikidata", "Q8801", "name", "Label",
                        "website", "https://example.org/a"),
                feature("n8802", 1, HERE, "wikidata", "Q8802", "name", "Invented Bakery",
                        "website", "https://example.org/b"));

        EnrichResult result = job.run(REGION, false);

        assertThat(rows("select concat_ws('|', qid, visit_check) from staging.osm_link order by 1"))
                .containsExactly("Q8801|to_review", "Q8802|names_fit");
        assertThat(rows("select concat_ws('|', qid, kind, detail) from ops.osm_finding where run_id = "
                + result.runId())).containsExactly("Q8801|name_mismatch|ours \"Label Q8801\", OpenStreetMap "
                        + "\"Label\"; named by both; 0 m apart");
        assertThat(checks(result.runId())).as("a place with hidden visit info still counts as shown")
                .containsExactly("osm_link_count_drop|BLOCKING|t|current=0 next=2 min=0");
        assertThat(output).contains("visit info checks: {names_fit=1, to_review=1}")
                // None of the shipped decisions is about a place of this test.
                .containsPattern("WARN.*Run " + result.runId() + ": \\d+ decisions in curiosity\\.osm\\.name-review"
                        + " match no main link")
                .doesNotContain("Label", "Invented Bakery");
    }

    // --- a run that fails ------------------------------------------------------------------------

    @Test
    void badChecksumLeavesStagingUntouched() {
        List<String> before = seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK));
        SERVER.on(datedPath("261222") + ".md5", r -> Response.ok("0".repeat(32) + "  " + extractName("261222")));

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(UpstreamException.class);

        assertThat(stagedOsmRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 1)
                .containsEntry("fetched", 0).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains(datedUrl("261222").toString()).contains("0".repeat(32));
        assertThat(FILTER.calls()).as("only the first run").hasSize(1);
        assertThat(recordedExtracts()).containsExactly(datedUrl("261221").toString());
        assertThat(cachedNames()).containsExactly(cachedExtracts("261221"));
    }

    @Test
    void filterFailureLeavesStagingUntouched() {
        List<String> before = seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK));
        RuntimeException failure = new IllegalStateException("The filter program failed with exit code 1");
        FILTER.failWith(failure);

        assertThatThrownBy(() -> job.run(REGION, true)).isSameAs(failure);

        assertThat(stagedOsmRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 1)
                .containsEntry("fetched", 0).containsEntry("raw_inserted", 0).containsEntry("enriched", 0);
        assertThat(errorMessage()).isEqualTo(failure.toString());
        assertThat(recordedExtracts()).as("its snapshot time is not known yet")
                .containsExactly(datedUrl("261221").toString());
    }

    @Test
    void noMatchingFeatureFailsEvenWithAcceptDrop() {
        List<String> before = seedOnePlace();
        publish("261222", feature("n8898", 1, HERE, "wikidata", "Q8898"));

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class);

        assertThat(stagedOsmRows()).isEqualTo(before);
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 1)
                .containsEntry("fetched", 0).containsEntry("enriched", 0);
        assertThat(errorMessage()).contains(datedUrl("261222").toString()).contains("no feature");
        assertThat(recordedExtracts()).containsExactly(datedUrl("261221").toString());
        assertThat(cachedNames()).containsExactly(cachedExtracts("261221", "261222"));
    }

    @Test
    void unreadableFilterOutputIsNotQuotedInTheRunLog() {
        List<String> before = seedOnePlace();
        publish("261222", "{\"type\":\"Feature\",\"properties\":{\"wikidata\":\"Q8801\",\"name\":\"Invented Secret\"");

        assertThatThrownBy(() -> job.run(REGION, false))
                .cause().as("there was something to leak").hasMessageContaining("Invented Secret");

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("fetched", 0);
        assertThat(errorMessage()).isEqualTo("java.lang.IllegalStateException: reading the filter's output failed"
                + " (IllegalStateException); the log has the details");
        assertThat(stagedOsmRows()).isEqualTo(before);
    }

    @Test
    void failedStagingWriteChangesNothingAndIsNotQuotedInTheRunLog() {
        List<String> before = seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK, "name", "Invented Secret"));

        // Postgres quotes the whole row when it breaks a check. The table is shared, so the check has to go again.
        jdbc.sql("""
                alter table staging.osm_feature add constraint it_osm_refused_name
                check (name is distinct from 'Invented Secret')""").update();
        try {
            assertThatThrownBy(() -> job.run(REGION, false))
                    .cause().as("there was something to leak")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("it_osm_refused_name")
                    .hasMessageContaining("w8801").hasMessageContaining("Invented Secret");
        } finally {
            jdbc.sql("alter table staging.osm_feature drop constraint it_osm_refused_name").update();
        }

        assertThat(errorMessage()).isEqualTo("java.lang.IllegalStateException: writing staging failed"
                + " (DataIntegrityViolationException); the log has the details");
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 1)
                .containsEntry("fetched", 1).containsEntry("raw_inserted", 1).containsEntry("enriched", 0);
        assertThat(stagedOsmRows()).isEqualTo(before);
        assertThat(cachedNames()).as("both extracts and no run folder")
                .containsExactly(cachedExtracts("261221", "261222"));
    }

    @Test
    void failureWhileCheckingNamesDoesNotQuoteAFeature() {
        List<String> before = seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK, "name", "Invented Secret"));
        doThrow(new IllegalStateException("cannot check Invented Secret"))
                .when(visitChecker).check(any(), any(), any(), any());

        assertThatThrownBy(() -> job.run(REGION, false))
                .cause().as("there was something to leak").hasMessageContaining("Invented Secret");

        assertThat(errorMessage()).isEqualTo("java.lang.IllegalStateException: checking names failed"
                + " (IllegalStateException); the log has the details");
        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("enriched", 0);
        assertThat(stagedOsmRows()).isEqualTo(before);
    }

    @Test
    void regionWithoutPlacesFails() {
        place("Q8801", "w8801");
        staging.retire("Q8801");
        place("Q8802", "w8802");
        jdbc.sql("update staging.place set region_code = :other where qid = 'Q8802'").param("other", OTHER_REGION)
                .update();
        publish("261221", feature("w8801", 3, BLOCK), feature("w8802", 3, BLOCK));

        assertThatThrownBy(() -> job.run(REGION, true)).isInstanceOf(IllegalStateException.class);

        assertThat(latestRun()).containsEntry("status", "FAILED").containsEntry("discovered", 0);
        assertThat(errorMessage()).contains(REGION).contains("run ingest first");
        assertThat(SERVER.requests()).as("nothing was asked of the server").hasSize(requestsAtStart);
    }

    @Test
    void regionWithoutExtractUrlRecordsNoRun() {
        long lastRun = lastRunId();

        assertThatThrownBy(() -> job.run(REGION_WITHOUT_URL, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(REGION_WITHOUT_URL).hasMessageContaining("osm-extract-url");
        assertThatThrownBy(() -> job.run("atlantis", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("atlantis");

        assertThat(lastRunId()).isEqualTo(lastRun);
    }

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK));
        RuntimeException failure = new IllegalStateException("filter broke");
        FILTER.failWith(failure);
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(failure).hasSuppressedException(databaseDown);

        assertThat(cachedNames()).as("no run folder").containsExactly(cachedExtracts("261221"));
    }

    /** Staging has been written by then, although the run log says FAILED. */
    @Test
    void runIsFailedWhenRecordingItsSuccessFails() {
        List<String> before = seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK));
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(runs).succeed(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(stagedOsmRows()).isNotEqualTo(before);
        assertThat(cachedNames()).as("only a success deletes the older extract")
                .containsExactly(cachedExtracts("261221", "261222"));
        assertThat(latestRun()).containsEntry("status", "FAILED");
        assertThat(errorMessage()).isEqualTo(databaseDown.toString());
    }

    @Test
    void logsHowEachRunEnded(CapturedOutput output) {
        seedTenPlacesAndPublishADrop();
        Object succeeded = latestRun().get("id");
        long stopped = job.run(REGION, false).runId();
        doThrow(new DataAccessResourceFailureException("database down")).when(qualityChecks).saveAll(anyLong(), any());
        assertThatThrownBy(() -> job.run(REGION, false)).hasMessage("database down");
        Object failed = latestRun().get("id");

        assertThat(RunEndings.of(EnrichOsmJob.class, output)).containsExactly(
                "INFO Run " + succeeded + " succeeded: " + new RunCounts(10, 10, 10, 0, 0, 0, 0, 0, 20),
                "ERROR Run " + stopped + " stopped by the drop guard, staging left unchanged: "
                        + "osm_link_count_drop: 7 of 10 (70%) < 80%",
                "ERROR Run " + failed + " failed after " + new RunCounts(10, 9, 0, 0, 2, 1, 0, 0, 0));
    }

    // --- files -----------------------------------------------------------------------------------

    @Test
    void failedRunKeepsCacheAndCleansRunFolder() {
        seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK));
        FILTER.failWith(new IllegalStateException("filter broke"));

        assertThatThrownBy(() -> job.run(REGION, false)).hasMessage("filter broke");

        assertThat(cachedNames()).as("both extracts and no run folder")
                .containsExactly(cachedExtracts("261221", "261222"));

        FILTER.failWith(null);
        assertThat(job.run(REGION, false).written()).isTrue();

        assertThat(downloadsOf("261222")).as("the retry used the cached file").isEqualTo(1);
        assertThat(cachedNames()).containsExactly(cachedExtracts("261222"));
    }

    @Test
    void extractOfAFailedRunIsDeletedByALaterSuccess() {
        seedOnePlace();
        publish("261222", feature("w8801", 3, BLOCK));
        FILTER.failWith(new IllegalStateException("filter broke"));
        assertThatThrownBy(() -> job.run(REGION, false)).hasMessage("filter broke");
        FILTER.failWith(null);
        publish("261223", feature("w8801", 3, BLOCK));

        assertThat(job.run(REGION, false).written()).isTrue();

        assertThat(recordedExtracts()).as("the failed run got no further than the download")
                .containsExactly(datedUrl("261221").toString(), datedUrl("261223").toString());
        assertThat(cachedNames()).containsExactly(cachedExtracts("261223"));
    }

    @Test
    void successDeletesOnlyThisAreasOlderExtracts() throws IOException {
        seedOnePlace();
        Files.writeString(cacheDir().resolve("notes.txt"), "mine");
        Files.writeString(cacheDir().resolve("washington-261201.osm.pbf"), "not downloaded by a run");
        Files.createDirectory(cacheDir().resolve("run-notes"));
        for (String other : List.of("oregon-261220.osm.pbf", extractName("261231"))) {
            Files.writeString(cacheDir().resolve(other), "another area, or newer");
            Files.writeString(cacheDir().resolve(other + ".md5"), "downloaded by a run");
        }
        publish("261222", feature("w8801", 3, BLOCK));

        job.run(REGION, false);

        assertThat(cachedNames()).containsExactly("notes.txt", "oregon-261220.osm.pbf", "oregon-261220.osm.pbf.md5",
                "run-notes", "washington-261201.osm.pbf", extractName("261222"), extractName("261222") + ".md5",
                extractName("261231"), extractName("261231") + ".md5");
    }

    @Test
    void currentExtractSurvives() {
        seedOnePlace();
        publish("261222", feature("w8801", 3, BLOCK));

        for (String run : List.of("the run that downloads it", "a run that finds it in the cache")) {
            assertThat(job.run(REGION, false).written()).isTrue();

            assertThat(cachedNames()).as(run).containsExactly(cachedExtracts("261222"));
        }
    }

    @Test
    void olderExtractThatCannotBeDeletedDoesNotFailTheRun(CapturedOutput output) throws IOException {
        seedOnePlace();
        // A folder with a file in it cannot be deleted like a file. Its name sorts before the other old extract.
        Files.createDirectory(cacheDir().resolve(extractName("261220")));
        Files.writeString(cacheDir().resolve(extractName("261220")).resolve("file"), "in the way");
        Files.writeString(cacheDir().resolve(extractName("261220") + ".md5"), "downloaded by a run");
        publish("261222", feature("w8801", 3, BLOCK));

        assertThat(job.run(REGION, false).written()).isTrue();

        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("error_message", null);
        assertThat(cachedNames()).as("the other old extract is gone")
                .containsExactly(cachedExtracts("261220", "261222"));
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains("261220")))
                .hasSize(1);
    }

    @Test
    void unreadableCacheAfterSuccessDoesNotFailTheRun() {
        seedOnePlace();
        publish("261222", feature("w8801", 4, MOVED_BLOCK));
        doAnswer(call -> {
            FileSystemUtils.deleteRecursively(cacheDir());
            return call.callRealMethod();
        }).when(runs).succeed(anyLong(), any());

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(cacheDir()).as("there was no folder to read").doesNotExist();
        assertThat(latestRun()).containsEntry("id", result.runId()).containsEntry("status", "SUCCEEDED")
                .containsEntry("error_message", null);
    }

    @Test
    void leftoverRunFolderIsEmptiedBeforeUse() throws IOException {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK));
        Path leftover = cacheDir().resolve("run-" + (lastRunId() + 1)).resolve("folder");
        Files.createDirectories(leftover);
        Files.writeString(leftover.resolve("file"), "old");
        Files.writeString(leftover.resolveSibling(FilterFiles.RELATIONS), "old");

        EnrichResult result = job.run(REGION, false);

        FakeExtractFilter.Call call = FILTER.calls().getFirst();
        assertThat(call.runDir()).isEqualTo(leftover.getParent()).hasFileName("run-" + result.runId());
        assertThat(call.filesBefore()).containsExactly(FilterFiles.FEATURE_PATTERNS, FilterFiles.RELATION_PATTERNS);
        assertThat(cachedNames()).containsExactly(cachedExtracts("261221"));
    }

    @Test
    void lockedRunFolderDoesNotHideASuccess(CapturedOutput output) {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK));
        FILTER.leaveLockedFile();

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("error_message", null);
        assertThat(output.getOut().lines()
                .filter(line -> line.contains("WARN") && line.contains("run-" + result.runId()))).hasSize(1);
    }

    @Test
    void lockedRunFolderDoesNotHideAFailure() {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK));
        FILTER.leaveLockedFile();
        RuntimeException failure = new IllegalStateException("filter broke");
        FILTER.failWith(failure);

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(failure);

        assertThat(latestRun()).containsEntry("status", "FAILED");
        assertThat(errorMessage()).isEqualTo(failure.toString());
        assertThat(cachedNames()).as("the folder could not be deleted")
                .containsExactly("run-" + latestRun().get("id"), extractName("261221"), extractName("261221") + ".md5");
    }

    // --- drop guard ------------------------------------------------------------------------------

    @Test
    void exactly80PercentIsWritten() {
        List<String> lines = seedTenPlaces();
        publish("261222", lines.subList(2, 10));

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly(
                "osm_link_count_drop|BLOCKING|t|current=10 next=8 min=8");
        assertThat(links()).hasSize(8);
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("skipped", 2);
    }

    @Test
    void below80PercentIsNotWritten() {
        List<String> before = seedTenPlacesAndPublishADrop();

        EnrichResult result = job.run(REGION, false);

        assertThat(result.written()).isFalse();
        assertThat(result.checks()).extracting(c -> c.name() + " " + c.passed())
                .containsExactly("osm_link_count_drop false");
        assertThat(result.counts()).isEqualTo(new RunCounts(10, 9, 3, 0, 2, 1, 0, 0, 0));
        assertThat(latestRun()).containsEntry("id", result.runId()).containsEntry("status", "FAILED")
                .containsEntry("error_message", "osm_link_count_drop: 7 of 10 (70%) < 80%")
                .containsEntry("discovered", 10).containsEntry("fetched", 9).containsEntry("raw_inserted", 3)
                .containsEntry("rejected", 2).containsEntry("skipped", 1).containsEntry("enriched", 0);
        assertThat(stagedOsmRows()).isEqualTo(before);
        // What explains the drop is kept.
        assertThat(checks(result.runId())).containsExactly(
                "osm_link_count_drop|BLOCKING|f|current=10 next=7 min=8");
        assertThat(findings(result.runId())).containsExactly(
                "Q8812|n8812|too_far", "Q8813|n8813|too_far", "Q8814|n8814|claim_not_found");
        assertThat(jdbc.sql("select count(*) from raw.osm_feature where run_id = :run").param("run", result.runId())
                .query(Integer.class).single()).isEqualTo(3);
        assertThat(cachedNames()).containsExactly(cachedExtracts("261221", "261222"));
    }

    @Test
    void acceptDropWritesFewerLinks() {
        seedTenPlacesAndPublishADrop();

        EnrichResult result = job.run(REGION, true);

        assertThat(result.written()).isTrue();
        assertThat(checks(result.runId())).containsExactly(
                "osm_link_count_drop|BLOCKING|t|current=10 next=7 min=8; overridden by --accept-drop");
        assertThat(links()).hasSize(9);
        assertThat(links().stream().filter(link -> link.endsWith("|too_far"))).hasSize(2);
        assertThat(rows("select name from staging.osm_feature where feature_id = 'n8811'")).containsExactly("Renamed");
        assertThat(latestRun()).containsEntry("status", "SUCCEEDED").containsEntry("error_message", null);
    }

    @Test
    void guardMessageStaysFirstWhenRecordingTheCheckFails() {
        List<String> before = seedTenPlacesAndPublishADrop();
        RuntimeException databaseDown = new DataAccessResourceFailureException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(databaseDown);

        assertThat(errorMessage()).isEqualTo("osm_link_count_drop: 7 of 10 (70%) < 80%; then " + databaseDown);
        assertThat(stagedOsmRows()).isEqualTo(before);
    }

    @Test
    void guardMessageStaysFirstWhenMarkingTheRunFailedFailsOnce() {
        seedTenPlacesAndPublishADrop();
        RuntimeException blip = new DataAccessResourceFailureException("blip");
        doThrow(blip).doCallRealMethod().when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(REGION, false)).isSameAs(blip);

        assertThat(latestRun()).containsEntry("status", "FAILED");
        assertThat(errorMessage()).isEqualTo("osm_link_count_drop: 7 of 10 (70%) < 80%; then " + blip);
    }

    // --- scenario --------------------------------------------------------------------------------

    private void place(String qid, String... claimedIds) {
        staging.place(qid, LATITUDE, LONGITUDE, fixtureRun);
        jdbc.sql("update staging.place set region_code = :region where qid = :qid")
                .param("region", REGION).param("qid", qid).update();
        for (String featureId : claimedIds) {
            staging.osmClaim(qid, featureId);
        }
    }

    /** A successful run with one linked place. Returns the staging rows it left. */
    private List<String> seedOnePlace() {
        place("Q8801", "w8801");
        publish("261221", feature("w8801", 3, BLOCK));
        assertThat(job.run(REGION, false).written()).isTrue();
        assertThat(links()).hasSize(1);
        return stagedOsmRows();
    }

    /** A successful run that shows ten places, Q8811 to Q8820. Returns the lines of its extract. */
    private List<String> seedTenPlaces() {
        List<String> lines = new ArrayList<>();
        IntStream.rangeClosed(8811, 8820).forEach(i -> {
            place("Q" + i, "n" + i);
            lines.add(feature("n" + i, 1, HERE, "wikidata", "Q" + i));
        });
        publish("261221", lines);
        assertThat(job.run(REGION, false).written()).isTrue();
        assertThat(links()).hasSize(10);
        return lines;
    }

    /**
     * Seven places are left to show: two features have moved far away and one is gone. Another one has a
     * new name, which would show in staging if the run wrote it. Returns the staging rows from before.
     */
    private List<String> seedTenPlacesAndPublishADrop() {
        List<String> lines = seedTenPlaces();
        lines.set(0, feature("n8811", 2, HERE, "wikidata", "Q8811", "name", "Renamed"));
        lines.set(1, feature("n8812", 2, FAR_AWAY, "wikidata", "Q8812"));
        lines.set(2, feature("n8813", 2, FAR_AWAY, "wikidata", "Q8813"));
        lines.remove(3);
        publish("261222", lines);
        return stagedOsmRows();
    }

    private static void publish(String date, String... lines) {
        publish(date, List.of(lines));
    }

    /** Makes the latest address lead to a new dated extract, taken at 21:00 on that day. */
    private static void publish(String date, List<String> lines) {
        String time = "20%s-%s-%sT21:00:00Z".formatted(date.substring(0, 2), date.substring(2, 4), date.substring(4));
        String content = time + "\n" + String.join("\n", lines) + "\n";
        String md5 = DigestUtils.md5DigestAsHex(content.getBytes(StandardCharsets.UTF_8));
        SERVER.on(LATEST, r -> Response.status(301).withHeader("Location", datedUrl(date).toString()));
        SERVER.on(datedPath(date) + ".md5", r -> Response.ok(md5 + "  " + extractName(date) + "\n"));
        SERVER.on(datedPath(date), r -> r.method().equals("HEAD") ? Response.status(200) : Response.ok(content));
    }

    /** One line as osmium exports it. Tags are given as key, value, key, value. */
    private static String feature(String id, int version, String geometry, String... tags) {
        String type = id.startsWith("n") ? "node" : "way";
        StringBuilder properties = new StringBuilder("\"@type\":\"%s\",\"@id\":%s,\"@version\":%d,\"@timestamp\":0"
                .formatted(type, id.substring(1), version));
        properties.append(",\"source\":\"invented\""); // so that no feature is without tags
        for (int i = 0; i < tags.length; i += 2) {
            properties.append(",\"%s\":\"%s\"".formatted(tags[i], tags[i + 1]));
        }
        return "{\"type\":\"Feature\",\"geometry\":" + geometry + ",\"properties\":{" + properties + "}}";
    }

    private static String area(String corners) {
        return "{\"type\":\"MultiPolygon\",\"coordinates\":[[[" + corners + "]]]}";
    }

    private static String extractName(String date) {
        return "washington-" + date + ".osm.pbf";
    }

    /** What the cache holds after a run downloaded these extracts: each with its checksum file. */
    private static String[] cachedExtracts(String... dates) {
        return Stream.of(dates).flatMap(date -> Stream.of(extractName(date), extractName(date) + ".md5"))
                .toArray(String[]::new);
    }

    private static String datedPath(String date) {
        return "/us/" + extractName(date);
    }

    private static URI datedUrl(String date) {
        return SERVER.uri(datedPath(date));
    }

    // --- assertion helpers -----------------------------------------------------------------------

    private static Path cacheDir() {
        return tempDir.resolve("cache");
    }

    /** Names of everything in the cache directory, sorted, so a leftover folder or partial file is noticed too. */
    private static List<String> cachedNames() {
        try (Stream<Path> files = Files.list(cacheDir())) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** How often the extract itself was downloaded during this test. */
    private long downloadsOf(String date) {
        return SERVER.requests().stream().skip(requestsAtStart)
                .filter(r -> r.method().equals("GET") && r.path().equals(datedPath(date))).count();
    }

    private List<String> links() {
        return rows("""
                select concat_ws('|', qid, feature_id, found_by, is_main, held_back_reason) from staging.osm_link
                order by 1""");
    }

    /** All staged OSM rows with every column, so equal lists mean that nothing was written. */
    private List<String> stagedOsmRows() {
        return rows("""
                select f::text from staging.osm_feature f
                union all select l::text from staging.osm_link l
                union all select e::text from staging.osm_extract e
                order by 1""");
    }

    /** The geometry in each of the feature's raw rows, oldest first, without the spaces Postgres adds. */
    private List<String> rawGeometries(String featureId) {
        return jdbc.sql("""
                select replace((payload -> 'geometry')::text, ' ', '') from raw.osm_feature
                where feature_id = :id order by id""").param("id", featureId).query(String.class).list();
    }

    private List<String> recordedExtracts() {
        return jdbc.sql("select source_url from raw.osm_extract where region_code = :region order by id")
                .param("region", REGION).query(String.class).list();
    }

    private List<String> findings(long runId) {
        return jdbc.sql("""
                select concat_ws('|', qid, feature_id, kind) from ops.osm_finding where run_id = :run order by 1""")
                .param("run", runId).query(String.class).list();
    }

    private List<String> checks(long runId) {
        return jdbc.sql("""
                select concat_ws('|', check_name, severity, passed, detail) from ops.quality_check_result
                where run_id = :run""").param("run", runId).query(String.class).list();
    }

    private Map<String, Object> latestRun() {
        return jdbc.sql("select * from ops.pipeline_runs where region_code = :region order by id desc limit 1")
                .param("region", REGION).query().singleRow();
    }

    private String errorMessage() {
        return (String) latestRun().get("error_message");
    }

    private long lastRunId() {
        return jdbc.sql("select last_value from ops.pipeline_runs_id_seq").query(Long.class).single();
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
