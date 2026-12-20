package com.curiosityengine.pipeline.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * End-to-end: real job, real Postgres, fake Wikidata. Each test uses its own region code and its
 * own QID range, so tests sharing the database cannot see each other's rows.
 */
class IngestRegionJobIT extends PostgresTestBase {

    static final FakeWikidataServer WIKIDATA = new FakeWikidataServer();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.wikidata.sparql-url", () -> WIKIDATA.uri("/sparql").toString());
        registry.add("curiosity.wikidata.api-url", () -> WIKIDATA.uri("/w/api.php").toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
        for (String code : List.of("it-first", "it-rerun", "it-fail", "it-batch", "it-bad")) {
            // One tile per region: a 1-degree box with 1-degree tiles.
            registry.add("curiosity.regions." + code + ".display-name", () -> code);
            registry.add("curiosity.regions." + code + ".bounds.south", () -> "10");
            registry.add("curiosity.regions." + code + ".bounds.west", () -> "10");
            registry.add("curiosity.regions." + code + ".bounds.north", () -> "11");
            registry.add("curiosity.regions." + code + ".bounds.east", () -> "11");
            registry.add("curiosity.regions." + code + ".tile-degrees", () -> "1");
        }
    }

    @AfterAll
    static void stopServer() {
        WIKIDATA.close();
    }

    @Autowired IngestRegionJob job;
    @Autowired RegionCatalog regions;
    @Autowired JdbcClient jdbc;

    @Test
    void firstRunLoadsRawAndStaging() {
        // Q1001, Q1002 good; Q1003 has no coordinates; Q1004 is reported missing by the API.
        serve(List.of("Q1001", "Q1002", "Q1003", "Q1004"), Map.of(
                "Q1001", place("Q1001", "Kubota Garden", true),
                "Q1002", place("Q1002", "dᶻidᶻəlal̓ič", true),
                "Q1003", place("Q1003", "Floating idea", false)));

        RunCounts counts = job.run("it-first");

        assertThat(counts).isEqualTo(new RunCounts(4, 3, 2, 1, 1));
        assertThat(latestRun("it-first")).containsEntry("status", "SUCCEEDED").containsEntry("raw_inserted", 3)
                .containsEntry("discovered", 4);
        assertThat(count("select count(*) from staging.place where region_code = 'it-first'")).isEqualTo(2);
        assertThat(jdbc.sql("select label from staging.place where qid = 'Q1002'").query(String.class).single())
                .isEqualTo("dᶻidᶻəlal̓ič");
        assertThat(jdbc.sql("select reason from ops.rejected_record where qid = 'Q1003'").query(String.class).list())
                .containsExactly("no coordinates");
    }

    @Test
    void secondRunIsIdempotent() {
        serve(List.of("Q2001", "Q2002"), Map.of(
                "Q2001", place("Q2001", "Gas Works Park", true),
                "Q2002", place("Q2002", "Fremont Troll", true)));

        job.run("it-rerun");
        int rawBefore = count("select count(*) from raw.wikidata_entity where region_code = 'it-rerun'");
        int stagedBefore = count("select count(*) from staging.place where region_code = 'it-rerun'");

        RunCounts second = job.run("it-rerun");

        assertThat(second.rawInserted()).isZero();
        assertThat(second.stagedUpserted()).isZero();
        assertThat(count("select count(*) from raw.wikidata_entity where region_code = 'it-rerun'")).isEqualTo(rawBefore);
        assertThat(count("select count(*) from staging.place where region_code = 'it-rerun'")).isEqualTo(stagedBefore);
        assertThat(latestRun("it-rerun")).containsEntry("status", "SUCCEEDED");
    }

    @Test
    void failedRunIsRecordedAndRerunRecovers() {
        List<String> qids = qidRange(3001, 60); // two batches: 50 + 10
        Map<String, String> entities = qids.stream().collect(Collectors.toMap(q -> q, q -> place(q, "Place " + q, true)));
        AtomicBoolean secondBatchBroken = new AtomicBoolean(true);
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids)));
        WIKIDATA.on("/w/api.php", r -> secondBatchBroken.get() && r.query().get("ids").startsWith("Q3051")
                ? Response.status(503)
                : Response.ok(entitiesResponse(r.query().get("ids"), entities)));

        assertThatThrownBy(() -> job.run("it-fail")).isInstanceOf(UpstreamException.class);

        Map<String, Object> failed = latestRun("it-fail");
        assertThat(failed).containsEntry("status", "FAILED").containsEntry("raw_inserted", 50);
        assertThat((String) failed.get("error_message")).contains("503");
        assertThat(count("select count(*) from raw.wikidata_entity where region_code = 'it-fail'")).isEqualTo(50);

        secondBatchBroken.set(false);
        RunCounts recovered = job.run("it-fail");

        assertThat(recovered.rawInserted()).isEqualTo(10);
        assertThat(recovered.stagedUpserted()).isEqualTo(10);
        assertThat(count("select count(*) from staging.place where region_code = 'it-fail'")).isEqualTo(60);
        assertThat(latestRun("it-fail")).containsEntry("status", "SUCCEEDED");
        assertThat(count("select count(*) from raw.wikidata_entity where region_code = 'it-fail'")).isEqualTo(60);
        assertThat(count("select count(distinct qid) from raw.wikidata_entity where region_code = 'it-fail'")).isEqualTo(60);
    }

    @Test
    void badItemIsRejectedWithoutFailingTheRun() {
        // Q5002's only coordinate has no latitude. Before validation it was staged at (0, 0) or
        // broke the run; either way every re-run would repeat it.
        String noLatitude = place("Q5002", "Half known", true).replace("\"latitude\":10.5,", "");
        serve(List.of("Q5001", "Q5002"), Map.of("Q5001", place("Q5001", "Good place", true), "Q5002", noLatitude));

        RunCounts counts = job.run("it-bad");

        assertThat(counts).isEqualTo(new RunCounts(2, 2, 1, 1, 0));
        assertThat(latestRun("it-bad")).containsEntry("status", "SUCCEEDED");
        assertThat(jdbc.sql("select reason from ops.rejected_record where qid = 'Q5002'").query(String.class).list())
                .containsExactly("invalid coordinates");
    }

    @Test
    void processesInBatchesOf50() {
        List<String> qids = qidRange(4001, 120);
        Map<String, String> entities = qids.stream().collect(Collectors.toMap(q -> q, q -> place(q, "Place " + q, true)));
        serve(qids, entities);
        int requestsBefore = WIKIDATA.requestsTo("/w/api.php").size();

        RunCounts counts = job.run("it-batch");

        assertThat(WIKIDATA.requestsTo("/w/api.php").size() - requestsBefore).isEqualTo(3);
        assertThat(counts.rawInserted()).isEqualTo(120);
    }

    @Test
    void cliRejectsUnknownRegion() throws Exception {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        IngestCommand command = new IngestCommand(job, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("ingest", "--region=atlantis"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("atlantis").contains("it-first");
    }

    @Test
    void cliRequiresIngestCommandAndRegion() throws Exception {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        IngestCommand command = new IngestCommand(job, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("ingest"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("Usage");
    }

    // --- helpers -----------------------------------------------------------------------------------

    private void serve(List<String> discovered, Map<String, String> entities) {
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(discovered)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
    }

    private static String sparql(List<String> qids) {
        String bindings = qids.stream()
                .map(q -> "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + q + "\"}}")
                .collect(Collectors.joining(","));
        return "{\"head\":{\"vars\":[\"item\"]},\"results\":{\"bindings\":[" + bindings + "]}}";
    }

    /** Mimics wbgetentities: known QIDs return their entity, unknown ones come back as "missing". */
    private static String entitiesResponse(String ids, Map<String, String> entities) {
        Set<String> requested = Arrays.stream(ids.split("\\|")).collect(Collectors.toSet());
        String body = requested.stream()
                .map(q -> "\"" + q + "\":" + entities.getOrDefault(q, "{\"id\":\"" + q + "\",\"missing\":\"\"}"))
                .collect(Collectors.joining(","));
        return "{\"entities\":{" + body + "},\"success\":1}";
    }

    private static String place(String qid, String label, boolean withCoordinates) {
        String p625 = withCoordinates
                ? "\"P625\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P625\",\"datavalue\":{\"value\":"
                        + "{\"latitude\":10.5,\"longitude\":10.5,\"globe\":\"http://www.wikidata.org/entity/Q2\"},"
                        + "\"type\":\"globecoordinate\"}},\"rank\":\"normal\"}]"
                : "";
        return "{\"type\":\"item\",\"id\":\"" + qid + "\",\"labels\":{\"en\":{\"language\":\"en\",\"value\":\""
                + label + "\"}},\"descriptions\":{},\"claims\":{" + p625 + "},\"sitelinks\":{}}";
    }

    private static List<String> qidRange(int start, int n) {
        return IntStream.range(start, start + n).mapToObj(i -> "Q" + i).toList();
    }

    private Map<String, Object> latestRun(String region) {
        return jdbc.sql("select * from ops.pipeline_runs where region_code = :r order by id desc limit 1")
                .param("r", region).query().singleRow();
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }
}
