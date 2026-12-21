package com.curiosityengine.pipeline.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeSparql;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The one-hop neighbor step inside a real ingest run: real job and Postgres, fake Wikidata. Own
 * server, own region codes, own QID ranges (places Q1xxxx, neighbors Q19xxx).
 */
class NeighborIngestIT extends PostgresTestBase {

    static final FakeWikidataServer WIKIDATA = new FakeWikidataServer();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.wikidata.sparql-url", () -> WIKIDATA.uri("/sparql").toString());
        registry.add("curiosity.wikidata.api-url", () -> WIKIDATA.uri("/w/api.php").toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
        for (String code : List.of("it-nb-architect", "it-nb-place", "it-nb-unchanged", "it-nb-missing", "it-nb-nolabel")) {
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
    void architectIsFetchedAndStagedAsTopic() {
        Map<String, String> entities = new ConcurrentHashMap<>(Map.of(
                "Q10001", place("Q10001", 1, "P84", "Q19001"),
                "Q19001", topic("Q19001", "An Architect", 5)));
        serve(List.of("Q10001"), Map.of("Q10001", 1L), Map.of("Q19001", 5L), entities);

        RunCounts counts = job.run("it-nb-architect");

        assertThat(counts).isEqualTo(new RunCounts(1, 2, 2, 1, 0, 0, 0, 1));
        assertThat(jdbc.sql("select label from staging.topic where qid = 'Q19001'").query(String.class).single())
                .isEqualTo("An Architect");
        assertThat(jdbc.sql("select region_code from raw.wikidata_entity where qid = 'Q19001'")
                .query(String.class).list()).singleElement().isNull();
    }

    @Test
    void linkTargetThatIsACurrentPlaceIsNotFetchedAsTopic() {
        Map<String, String> entities = Map.of(
                "Q10101", place("Q10101", 1, "P361", "Q10102"),
                "Q10102", place("Q10102", 1));
        serve(List.of("Q10101", "Q10102"), Map.of("Q10101", 1L, "Q10102", 1L), Map.of(), entities);
        int sparqlBefore = WIKIDATA.requestsTo("/sparql").size();
        int apiBefore = WIKIDATA.requestsTo("/w/api.php").size();

        RunCounts counts = job.run("it-nb-place");

        // Only the tile query and the one place batch: no revision query, no neighbor fetch.
        assertThat(WIKIDATA.requestsTo("/sparql").size() - sparqlBefore).isEqualTo(1);
        assertThat(WIKIDATA.requestsTo("/w/api.php").size() - apiBefore).isEqualTo(1);
        assertThat(counts.fetched()).isEqualTo(2);
        assertThat(counts.topicsStaged()).isZero();
        assertThat(jdbc.sql("select count(*) from staging.topic where qid = 'Q10102'").query(Integer.class).single())
                .isZero();
    }

    @Test
    void unchangedNeighborIsNotRefetched() {
        Map<String, String> entities = new ConcurrentHashMap<>(Map.of(
                "Q10201", place("Q10201", 1, "P84", "Q19201"),
                "Q19201", topic("Q19201", "Steady Architect", 5)));
        serve(List.of("Q10201"), Map.of("Q10201", 1L), Map.of("Q19201", 5L), entities);
        RunCounts first = job.run("it-nb-unchanged");
        int apiBefore = WIKIDATA.requestsTo("/w/api.php").size();

        RunCounts second = job.run("it-nb-unchanged");

        assertThat(first.topicsStaged()).isEqualTo(1);
        assertThat(WIKIDATA.requestsTo("/w/api.php").size() - apiBefore).isZero();
        assertThat(second.fetched()).isZero();
        assertThat(second.rawInserted()).isZero();
        assertThat(second.topicsStaged()).isZero(); // re-derived from raw, but nothing changed
        assertThat(jdbc.sql("select count(*) from staging.topic where qid = 'Q19201'").query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void missingNeighborRemovesTopic() {
        Map<String, String> entities = new ConcurrentHashMap<>(Map.of(
                "Q10301", place("Q10301", 1, "P84", "Q19301"),
                "Q19301", topic("Q19301", "Soon Gone", 5)));
        Map<String, Long> neighborRevisions = new ConcurrentHashMap<>(Map.of("Q19301", 5L));
        serve(List.of("Q10301"), Map.of("Q10301", 1L), neighborRevisions, entities);
        job.run("it-nb-missing");
        assertThat(jdbc.sql("select count(*) from staging.topic where qid = 'Q19301'").query(Integer.class).single())
                .isEqualTo(1);

        neighborRevisions.put("Q19301", 6L);
        entities.remove("Q19301"); // the entity API now reports it as missing
        RunCounts second = job.run("it-nb-missing");

        assertThat(second.skipped()).isEqualTo(1);
        assertThat(second.topicsStaged()).isZero();
        assertThat(jdbc.sql("select count(*) from staging.topic where qid = 'Q19301'").query(Integer.class).single())
                .isZero();
    }

    @Test
    void labelLessNeighborIsRejectedAndNotStaged() {
        Map<String, String> entities = Map.of(
                "Q10401", place("Q10401", 1, "P84", "Q19401"),
                "Q19401", "{\"type\":\"item\",\"lastrevid\":5,\"id\":\"Q19401\",\"labels\":{},\"descriptions\":{},"
                        + "\"claims\":{},\"sitelinks\":{}}");
        serve(List.of("Q10401"), Map.of("Q10401", 1L), Map.of("Q19401", 5L), entities);

        RunCounts counts = job.run("it-nb-nolabel");

        assertThat(counts.rejected()).isEqualTo(1);
        assertThat(counts.topicsStaged()).isZero();
        assertThat(jdbc.sql("select count(*) from staging.topic where qid = 'Q19401'").query(Integer.class).single())
                .isZero();
        assertThat(jdbc.sql("select reason from ops.rejected_record where qid = 'Q19401'").query(String.class).list())
                .containsExactly("no label");
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Tile discovery serves {@code discovered}; revision queries serve {@code neighborRevisions}; entities by QID. */
    private static void serve(List<String> discovered, Map<String, Long> placeRevisions,
            Map<String, Long> neighborRevisions, Map<String, String> entities) {
        WIKIDATA.on("/sparql", FakeSparql.handler(() -> FakeSparql.bindings(discovered, placeRevisions),
                () -> neighborRevisions));
        WIKIDATA.on("/w/api.php", r -> Response.ok(entitiesResponse(r.query().get("ids"), entities)));
    }

    /** A place at (10.5, 10.5); {@code link} is an optional property and target pair. */
    private static String place(String qid, long revision, String... link) {
        String claims = "\"P625\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P625\",\"datavalue\":{\"value\":"
                + "{\"latitude\":10.5,\"longitude\":10.5,\"globe\":\"http://www.wikidata.org/entity/Q2\"},"
                + "\"type\":\"globecoordinate\"}},\"rank\":\"normal\"}]";
        if (link.length == 2) {
            claims += ",\"" + link[0] + "\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"" + link[0]
                    + "\",\"datavalue\":{\"value\":{\"entity-type\":\"item\",\"id\":\"" + link[1]
                    + "\"},\"type\":\"wikibase-entityid\"}},\"rank\":\"normal\"}]";
        }
        return "{\"type\":\"item\",\"lastrevid\":" + revision + ",\"id\":\"" + qid + "\",\"labels\":{\"en\":"
                + "{\"language\":\"en\",\"value\":\"Place " + qid + "\"}},\"descriptions\":{},\"claims\":{" + claims
                + "},\"sitelinks\":{}}";
    }

    private static String topic(String qid, String label, long revision) {
        return "{\"type\":\"item\",\"lastrevid\":" + revision + ",\"id\":\"" + qid + "\",\"labels\":{\"en\":"
                + "{\"language\":\"en\",\"value\":\"" + label + "\"}},\"descriptions\":{},\"claims\":{},\"sitelinks\":{}}";
    }

    /** Mimics wbgetentities: known QIDs return their entity, unknown ones come back as "missing". */
    private static String entitiesResponse(String ids, Map<String, String> entities) {
        Set<String> requested = Arrays.stream(ids.split("\\|")).collect(Collectors.toSet());
        String body = requested.stream()
                .map(q -> "\"" + q + "\":" + entities.getOrDefault(q, "{\"id\":\"" + q + "\",\"missing\":\"\"}"))
                .collect(Collectors.joining(","));
        return "{\"entities\":{" + body + "},\"success\":1}";
    }
}
