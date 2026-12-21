package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunStatus;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FakeEntities;
import com.curiosityengine.pipeline.wikidata.FakeSparql;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The whole M2 path: ingest a region from a fake Wikidata (places plus one architect neighbor),
 * then build the graph. Own region code and QID ranges (places Q30xxx, neighbor Q39xxx).
 */
class IngestThenBuildGraphIT extends PostgresTestBase {

    static final FakeWikidataServer WIKIDATA = new FakeWikidataServer();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.wikidata.sparql-url", () -> WIKIDATA.uri("/sparql").toString());
        registry.add("curiosity.wikidata.api-url", () -> WIKIDATA.uri("/w/api.php").toString());
        registry.add("curiosity.http.min-delay-ms", () -> "0");
        registry.add("curiosity.regions.it-e2e.display-name", () -> "it-e2e");
        registry.add("curiosity.regions.it-e2e.bounds.south", () -> "10");
        registry.add("curiosity.regions.it-e2e.bounds.west", () -> "10");
        registry.add("curiosity.regions.it-e2e.bounds.north", () -> "11");
        registry.add("curiosity.regions.it-e2e.bounds.east", () -> "11");
        registry.add("curiosity.regions.it-e2e.tile-degrees", () -> "1");
    }

    @AfterAll
    static void stopServer() {
        WIKIDATA.close();
    }

    @Autowired IngestRegionJob ingest;
    @Autowired BuildGraphJob build;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clear() {
        new StagingFixtures(jdbc).clearAll();
    }

    @Test
    void ingestedRegionBuildsIntoCuratedGraph() {
        Map<String, String> entities = Map.of(
                "Q30001", FakeEntities.place("Q30001", 1, "P84", "Q39001"),
                "Q30002", FakeEntities.place("Q30002", 1, "P84", "Q39001"),
                "Q30003", FakeEntities.place("Q30003", 1),
                "Q39001", FakeEntities.topic("Q39001", "An Architect", 5));
        WIKIDATA.on("/sparql", FakeSparql.handler(
                () -> FakeSparql.bindings(List.of("Q30001", "Q30002", "Q30003"),
                        Map.of("Q30001", 1L, "Q30002", 1L, "Q30003", 1L)),
                () -> Map.of("Q39001", 5L)));
        WIKIDATA.on("/w/api.php", r -> Response.ok(FakeEntities.entitiesResponse(r.query().get("ids"), entities)));

        ingest.run("it-e2e");
        BuildResult result = build.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(runs.find(result.runId()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(jdbc.sql("select qid from curated.item where kind = 'place' order by qid")
                .query(String.class).list()).containsExactly("Q30001", "Q30002", "Q30003");
        assertThat(jdbc.sql("select label from curated.item where kind = 'topic' and qid = 'Q39001'")
                .query(String.class).list()).containsExactly("An Architect");
        assertThat(jdbc.sql("select src_qid from curated.edge where edge_type = 'architect' and dst_qid = 'Q39001' "
                + "order by src_qid").query(String.class).list()).containsExactly("Q30001", "Q30002");
    }
}
