package com.curiosityengine.pipeline.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
        for (String code : List.of("it-first", "it-rerun", "it-fail", "it-batch", "it-bad", "it-unchanged", "it-changed",
                "it-rederive", "it-reject", "it-outside", "it-skipped", "it-links", "it-retire", "it-return", "it-retfail",
                "it-empty")) {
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
    @Autowired JdbcClient jdbc;

    @Test
    void firstRunLoadsRawAndStaging() {
        // Q1001, Q1002 good; Q1003 has no coordinates; Q1004 is reported missing by the API.
        serve(List.of("Q1001", "Q1002", "Q1003", "Q1004"), Map.of(
                "Q1001", place("Q1001", "Kubota Garden", true),
                "Q1002", place("Q1002", "dᶻidᶻəlal̓ič", true),
                "Q1003", place("Q1003", "Floating idea", false)));

        RunCounts counts = job.run("it-first");

        assertThat(counts).isEqualTo(new RunCounts(4, 4, 3, 2, 1, 1, 0, 0));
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
        // The fetch phase failed before staging was derived, so the failed run staged nothing.
        assertThat(count("select count(*) from staging.place where region_code = 'it-fail'")).isZero();

        secondBatchBroken.set(false);
        RunCounts recovered = job.run("it-fail");

        // The failed run stored 50 raw rows but staged none; the re-run heals that from raw.
        assertThat(recovered.rawInserted()).isEqualTo(10);
        assertThat(recovered.stagedUpserted()).isEqualTo(60);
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

        assertThat(counts).isEqualTo(new RunCounts(2, 2, 2, 1, 1, 0, 0, 0));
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
    void rerunWithUnchangedRevisionsMakesNoEntityCalls() {
        List<String> qids = qidRange(6001, 3);
        Map<String, Long> revisions = Map.of("Q6001", 10L, "Q6002", 20L, "Q6003", 30L);
        Map<String, String> entities = qids.stream()
                .collect(Collectors.toMap(q -> q, q -> place(q, "Place " + q, true, revisions.get(q))));
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids, revisions)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));

        RunCounts first = job.run("it-unchanged");
        int callsBefore = WIKIDATA.requestsTo("/w/api.php").size();
        RunCounts second = job.run("it-unchanged");

        assertThat(first.fetched()).isEqualTo(3);
        assertThat(WIKIDATA.requestsTo("/w/api.php").size() - callsBefore).isZero();
        assertThat(second.fetched()).isZero();
        assertThat(second.discovered()).isEqualTo(3);
        assertThat(second.rawInserted()).isZero();
        assertThat(count("select count(*) from staging.place where region_code = 'it-unchanged'")).isEqualTo(3);
    }

    @Test
    void changedRevisionIsRefetched() {
        List<String> qids = qidRange(7001, 3);
        Map<String, Long> before = Map.of("Q7001", 10L, "Q7002", 20L, "Q7003", 30L);
        Map<String, Long> after = Map.of("Q7001", 10L, "Q7002", 21L, "Q7003", 30L);
        AtomicReference<Map<String, Long>> current = new AtomicReference<>(before);
        AtomicReference<String> label = new AtomicReference<>("Old name");
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids, current.get())));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), qids.stream()
                .collect(Collectors.toMap(q -> q, q -> place(q, q.equals("Q7002") ? label.get() : "Place " + q, true,
                        current.get().get(q)))))));
        job.run("it-changed");
        int callsBefore = WIKIDATA.requestsTo("/w/api.php").size();

        current.set(after);
        label.set("New name");
        RunCounts second = job.run("it-changed");

        var calls = WIKIDATA.requestsTo("/w/api.php");
        assertThat(calls.size() - callsBefore).isEqualTo(1);
        assertThat(calls.getLast().query().get("ids")).isEqualTo("Q7002");
        assertThat(second.fetched()).isEqualTo(1);
        assertThat(second.rawInserted()).isEqualTo(1);
        assertThat(second.stagedUpserted()).isEqualTo(1);
        assertThat(jdbc.sql("select label from staging.place where qid = 'Q7002'").query(String.class).single())
                .isEqualTo("New name");
    }

    @Test
    void unchangedItemsAreReDerivedFromRaw() {
        List<String> qids = qidRange(8001, 2);
        Map<String, Long> revisions = Map.of("Q8001", 10L, "Q8002", 20L);
        serveRevisions(qids, revisions, q -> place(q, "Place " + q, true, revisions.get(q)));
        job.run("it-rederive");
        jdbc.sql("delete from staging.place where qid = 'Q8001'").update();
        int callsBefore = WIKIDATA.requestsTo("/w/api.php").size();

        RunCounts second = job.run("it-rederive");

        assertThat(WIKIDATA.requestsTo("/w/api.php").size() - callsBefore).isZero();
        assertThat(second.fetched()).isZero();
        assertThat(second.stagedUpserted()).isEqualTo(1);
        assertThat(count("select count(*) from staging.place where region_code = 'it-rederive'")).isEqualTo(2);
    }

    @Test
    void rejectedNewRevisionDeletesStagedPlace() {
        List<String> qids = qidRange(8101, 1);
        AtomicReference<Map<String, Long>> revisions = new AtomicReference<>(Map.of("Q8101", 10L));
        AtomicBoolean hasCoordinates = new AtomicBoolean(true);
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids, revisions.get())));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"),
                Map.of("Q8101", place("Q8101", "Fading place", hasCoordinates.get(), revisions.get().get("Q8101"))))));
        job.run("it-reject");
        assertThat(count("select count(*) from staging.place where qid = 'Q8101'")).isEqualTo(1);

        revisions.set(Map.of("Q8101", 11L));
        hasCoordinates.set(false);
        RunCounts second = job.run("it-reject");

        assertThat(second.rejected()).isEqualTo(1);
        assertThat(count("select count(*) from staging.place where qid = 'Q8101'")).isZero();
        assertThat(jdbc.sql("select reason from ops.rejected_record where qid = 'Q8101'").query(String.class).list())
                .containsExactly("no coordinates");
    }

    @Test
    void outsideRegionCoordinateIsRejected() {
        serve(List.of("Q8201"), Map.of("Q8201", entity("Q8201", "Far away", 12.0, 12.0, null, "")));

        RunCounts counts = job.run("it-outside");

        assertThat(counts.rejected()).isEqualTo(1);
        assertThat(counts.stagedUpserted()).isZero();
        assertThat(count("select count(*) from staging.place where qid = 'Q8201'")).isZero();
        assertThat(jdbc.sql("select reason from ops.rejected_record where qid = 'Q8201'").query(String.class).list())
                .containsExactly("outside region");
    }

    @Test
    void skippedItemIsRemovedFromStaging() {
        List<String> qids = qidRange(8301, 1);
        AtomicReference<Map<String, Long>> revisions = new AtomicReference<>(Map.of("Q8301", 10L));
        Map<String, String> entities = new java.util.concurrent.ConcurrentHashMap<>(
                Map.of("Q8301", place("Q8301", "Soon deleted", true, 10L)));
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids, revisions.get())));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
        job.run("it-skipped");
        assertThat(count("select count(*) from staging.place where qid = 'Q8301'")).isEqualTo(1);

        revisions.set(Map.of("Q8301", 11L));
        entities.clear(); // the entity API now reports it as missing
        RunCounts second = job.run("it-skipped");

        assertThat(second.skipped()).isEqualTo(1);
        assertThat(count("select count(*) from staging.place where qid = 'Q8301'")).isZero();
    }

    @Test
    void linksAreStaged() {
        String links = ",\"P84\":[" + itemStatement("P84", "Q8402") + "],\"P131\":[" + itemStatement("P131", "Q8403") + "]";
        serve(List.of("Q8401"), Map.of("Q8401", entity("Q8401", "Linked place", 10.5, 10.5, null, links)));

        job.run("it-links");

        assertThat(jdbc.sql("select property || '>' || dst_qid from staging.place_link where src_qid = 'Q8401'")
                .query(String.class).list()).containsExactly("P84>Q8402");
    }

    @Test
    void itemMissingFromDiscoveryIsRetired() {
        List<String> both = List.of("Q9001", "Q9002");
        AtomicReference<List<String>> discovered = new AtomicReference<>(both);
        serveDiscovered(both, discovered);
        job.run("it-retire");
        assertThat(retiredAt("Q9002")).isNull();

        discovered.set(List.of("Q9001"));
        RunCounts second = job.run("it-retire");

        assertThat(retiredAt("Q9002")).isNotNull();
        assertThat(retiredAt("Q9001")).isNull();
        assertThat(second.retired()).isEqualTo(1);
        assertThat(latestRun("it-retire")).containsEntry("retired", 1);
        assertThat(count("select count(*) from staging.place where qid = 'Q9002'")).isEqualTo(1);
    }

    @Test
    void retiredItemReturnsWhenRediscovered() {
        List<String> both = List.of("Q9101", "Q9102");
        AtomicReference<List<String>> discovered = new AtomicReference<>(both);
        serveDiscovered(both, discovered);
        job.run("it-return");
        discovered.set(List.of("Q9101"));
        job.run("it-return");
        assertThat(retiredAt("Q9102")).isNotNull();

        discovered.set(both);
        RunCounts third = job.run("it-return");

        assertThat(retiredAt("Q9102")).isNull();
        assertThat(third.retired()).isZero();
    }

    @Test
    void failedRunRetiresNothing() {
        List<String> both = List.of("Q9201", "Q9202");
        AtomicReference<List<String>> discovered = new AtomicReference<>(both);
        AtomicReference<Long> revisionOfA = new AtomicReference<>(10L);
        AtomicBoolean broken = new AtomicBoolean(false);
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(discovered.get(),
                Map.of("Q9201", revisionOfA.get(), "Q9202", 10L))));
        WIKIDATA.on("/w/api.php", r -> broken.get()
                ? Response.status(500)
                : Response.ok(entitiesResponse(r.query().get("ids"), Map.of(
                        "Q9201", place("Q9201", "A", true, revisionOfA.get()),
                        "Q9202", place("Q9202", "B", true, 10L)))));
        job.run("it-retfail");

        discovered.set(List.of("Q9201"));
        revisionOfA.set(11L); // a changed revision, so the 500 is really hit
        broken.set(true);
        assertThatThrownBy(() -> job.run("it-retfail")).isInstanceOf(UpstreamException.class);

        assertThat(latestRun("it-retfail")).containsEntry("status", "FAILED");
        assertThat(retiredAt("Q9202")).isNull();
    }

    @Test
    void emptyDiscoveryFailsWithoutRetiring() {
        List<String> both = List.of("Q9301", "Q9302");
        AtomicReference<List<String>> discovered = new AtomicReference<>(both);
        serveDiscovered(both, discovered);
        job.run("it-empty");

        discovered.set(List.of());
        assertThatThrownBy(() -> job.run("it-empty"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("discovery returned no items");

        assertThat(latestRun("it-empty")).containsEntry("status", "FAILED");
        assertThat((String) latestRun("it-empty").get("error_message")).contains("discovery returned no items");
        assertThat(count("select count(*) from staging.place where region_code = 'it-empty' and retired_at is not null"))
                .isZero();
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Discovery serves whatever {@code discovered} holds; the entity API knows every QID in {@code all}. */
    private void serveDiscovered(List<String> all, AtomicReference<List<String>> discovered) {
        Map<String, Long> revisions = all.stream().collect(Collectors.toMap(q -> q, q -> 10L));
        Map<String, String> entities = all.stream().collect(Collectors.toMap(q -> q, q -> place(q, "Place " + q, true, 10L)));
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(discovered.get(), revisions)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
    }

    private Object retiredAt(String qid) {
        return jdbc.sql("select retired_at from staging.place where qid = :q").param("q", qid).query().singleRow()
                .get("retired_at");
    }

    private void serve(List<String> discovered, Map<String, String> entities) {
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(discovered)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
    }

    /** Serves fixed revisions in discovery and the entity built by {@code entityFor} for each QID. */
    private void serveRevisions(List<String> qids, Map<String, Long> revisions,
            java.util.function.Function<String, String> entityFor) {
        Map<String, String> entities = qids.stream().collect(Collectors.toMap(q -> q, entityFor));
        WIKIDATA.on("/sparql", r -> Response.ok(sparql(qids, revisions)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
    }

    private static String itemStatement(String property, String target) {
        return "{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"" + property + "\",\"datavalue\":{\"value\":"
                + "{\"entity-type\":\"item\",\"id\":\"" + target + "\"},\"type\":\"wikibase-entityid\"}},\"rank\":\"normal\"}";
    }

    private static String sparql(List<String> qids) {
        return sparql(qids, Map.of());
    }

    /** Discovery response; QIDs missing from {@code revisions} come back without a {@code rev} binding. */
    private static String sparql(List<String> qids, Map<String, Long> revisions) {
        String bindings = qids.stream()
                .map(q -> "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + q + "\"}"
                        + (revisions.containsKey(q)
                                ? ",\"rev\":{\"type\":\"literal\",\"datatype\":\"http://www.w3.org/2001/XMLSchema#integer\","
                                        + "\"value\":\"" + revisions.get(q) + "\"}"
                                : "")
                        + "}")
                .collect(Collectors.joining(","));
        return "{\"head\":{\"vars\":[\"item\",\"rev\"]},\"results\":{\"bindings\":[" + bindings + "]}}";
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
        return place(qid, label, withCoordinates, null);
    }

    /** An entity as wbgetentities returns it; {@code lastrevid} is omitted when {@code revision} is null. */
    private static String place(String qid, String label, boolean withCoordinates, Long revision) {
        return withCoordinates ? entity(qid, label, 10.5, 10.5, revision, "") : entity(qid, label, null, null, revision, "");
    }

    /**
     * Builds an entity; no coordinate statement when {@code lat} is null. {@code extraClaims} is a
     * fragment starting with a comma, e.g. {@code ,"P84":[...]}.
     */
    private static String entity(String qid, String label, Double lat, Double lon, Long revision, String extraClaims) {
        String p625 = lat != null
                ? "\"P625\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P625\",\"datavalue\":{\"value\":"
                        + "{\"latitude\":" + lat + ",\"longitude\":" + lon + ",\"globe\":\"http://www.wikidata.org/entity/Q2\"},"
                        + "\"type\":\"globecoordinate\"}},\"rank\":\"normal\"}]"
                : "";
        String claims = lat == null && extraClaims.startsWith(",") ? extraClaims.substring(1) : p625 + extraClaims;
        String lastrevid = revision == null ? "" : "\"lastrevid\":" + revision + ",";
        return "{\"type\":\"item\"," + lastrevid + "\"id\":\"" + qid + "\",\"labels\":{\"en\":{\"language\":\"en\",\"value\":\""
                + label + "\"}},\"descriptions\":{},\"claims\":{" + claims + "},\"sitelinks\":{}}";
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
