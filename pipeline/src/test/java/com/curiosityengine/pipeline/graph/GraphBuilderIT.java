package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

class GraphBuilderIT extends PostgresTestBase {

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    long runId;

    StagingFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    private GraphStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId));
    }

    private void place(String qid, double lat, double lon) {
        fixtures.place(qid, lat, lon, runId);
    }

    private void retire(String qid) {
        fixtures.retire(qid);
    }

    private void topic(String qid) {
        fixtures.topic(qid, runId);
    }

    private void link(String src, String property, String dst) {
        fixtures.link(src, property, dst);
    }

    private List<String> kinds(String qid) {
        return jdbc.sql("select kind from curated.item where qid = :q").param("q", qid)
                .query(String.class).list();
    }

    private int edgeCount(String type) {
        return jdbc.sql("select count(*) from curated.edge where edge_type = :t").param("t", type)
                .query(Integer.class).single();
    }

    @Test
    void buildsCurrentPlacesAndLinkedTopics() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 48.0, -122.0);
        retire("Q1002");
        topic("Q2001");
        topic("Q2002"); // not linked from any current place
        link("Q1001", "P84", "Q2001");

        GraphStats stats = rebuild();

        assertThat(kinds("Q1001")).containsExactly("place");
        assertThat(kinds("Q1002")).isEmpty();
        assertThat(kinds("Q2001")).containsExactly("topic");
        assertThat(kinds("Q2002")).isEmpty();
        assertThat(stats.places()).isEqualTo(1);
        assertThat(stats.topics()).isEqualTo(1);
        assertThat(jdbc.sql("select distinct license from curated.item").query(String.class).list())
                .containsExactly("CC0-1.0");
        assertThat(jdbc.sql("select distinct source_run_id from curated.item").query(Long.class).list())
                .containsExactly(runId);
    }

    @Test
    void placeWinsOverTopicForSameQid() {
        place("Q1001", 47.0, -122.0);
        place("Q1003", 47.5, -122.0);
        topic("Q1003");
        link("Q1001", "P361", "Q1003");

        GraphStats stats = rebuild();

        assertThat(kinds("Q1003")).containsExactly("place");
        assertThat(stats.topics()).isZero();
        assertThat(edgeCount("part_of")).isEqualTo(1);
    }

    @Test
    void outOfRegionPlaceTargetBecomesTopic() {
        place("Q1001", 47.0, -122.0);
        topic("Q3001"); // a place in a region that was never ingested: only in staging.topic
        link("Q1001", "P138", "Q3001");

        rebuild();

        assertThat(jdbc.sql("select kind, geog is null as no_geog from curated.item where qid = 'Q3001'")
                .query().singleRow())
                .containsEntry("kind", "topic")
                .containsEntry("no_geog", true);
    }

    @Test
    void artistOfAMomentBecomesATopic() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 48.0, -122.0);
        retire("Q1002");
        topic("Q2001");
        topic("Q2002"); // the artist of a retired place
        fixtures.artistMoment("Q1001", "Q2001", runId);
        fixtures.artistMoment("Q1002", "Q2002", runId);

        GraphStats stats = rebuild();

        assertThat(kinds("Q2001")).containsExactly("topic");
        assertThat(kinds("Q2002")).isEmpty();
        assertThat(stats.topics()).isEqualTo(1);
        assertThat(stats.linksTotal()).as("counts Wikidata links only").isZero();
        assertThat(stats.linksUnresolved()).isZero();
    }

    @Test
    void artistWithoutATopicIsNotAnUnresolvedLink() {
        place("Q1001", 47.0, -122.0);
        fixtures.artistMoment("Q1001", "Q2001", runId); // the topic could not be staged

        GraphStats stats = rebuild();

        assertThat(kinds("Q2001")).isEmpty();
        assertThat(stats.linksUnresolved()).isZero();
    }

    @Test
    void propertyEdgesMapToEdgeTypes() {
        place("Q1001", 47.0, -122.0);
        topic("Q2001");
        link("Q1001", "P84", "Q2001");

        GraphStats stats = rebuild();

        var edge = jdbc.sql("select edge_type, property, distance_m from curated.edge where src_qid = 'Q1001'")
                .query().singleRow();
        assertThat(edge).containsEntry("edge_type", "architect").containsEntry("property", "P84")
                .containsEntry("distance_m", null);
        assertThat(stats.edgesByType()).containsEntry("architect", 1);
    }

    @Test
    void unresolvedLinksAreDroppedAndCounted() {
        place("Q1001", 47.0, -122.0);
        topic("Q2001");
        link("Q1001", "P84", "Q2001");
        link("Q1001", "P149", "Q9999"); // neither a place nor a topic

        GraphStats stats = rebuild();

        assertThat(stats.linksTotal()).isEqualTo(2);
        assertThat(stats.linksUnresolved()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from curated.edge").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void nearbyRespectsKAndRadius() {
        place("Q1000", 47.6205, -122.3493); // Space Needle
        place("Q1999", 47.6510, -122.3473); // Fremont Troll, about 3.4 km away
        // Nine synthetic places, each 0.0005-0.002 degrees away (roughly 40-230 m).
        for (int i = 0; i < 9; i++) {
            double dLat = (i % 3 == 0 ? 1 : -1) * (0.0005 + 0.00015 * i);
            double dLon = (i % 2 == 0 ? 1 : -1) * (0.0006 + 0.00012 * (8 - i));
            place("Q" + (1100 + i), 47.6205 + dLat, -122.3493 + dLon);
        }

        rebuild();

        List<String> nearby = jdbc.sql("""
                select dst_qid from curated.edge where src_qid = 'Q1000' and edge_type = 'nearby'
                """).query(String.class).list();
        List<String> expected = new ArrayList<>(jdbc.sql("""
                select b.qid from curated.item a, curated.item b
                where a.qid = 'Q1000' and b.kind = 'place' and b.qid <> a.qid
                  and ST_DWithin(a.geog, b.geog, 1500)
                order by ST_Distance(a.geog, b.geog)
                limit 8
                """).query(String.class).list());
        assertThat(expected).hasSize(8).doesNotContain("Q1999");
        assertThat(nearby).hasSize(8).containsExactlyInAnyOrderElementsOf(expected).doesNotContain("Q1999");
        // The ninth-closest synthetic place is excluded.
        assertThat(jdbc.sql("select count(*) from curated.edge where dst_qid = 'Q1999' and edge_type = 'nearby'")
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from curated.edge where src_qid = 'Q1999' and edge_type = 'nearby'")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void nearbyEdgeCarriesDistance() {
        place("Q1000", 47.6205, -122.3493); // Space Needle
        place("Q1010", 47.6215, -122.3481); // MoPOP

        rebuild();

        var edge = jdbc.sql("""
                select property, distance_m from curated.edge
                where src_qid = 'Q1000' and dst_qid = 'Q1010' and edge_type = 'nearby'
                """).query().singleRow();
        assertThat(edge.get("property")).isNull();
        assertThat((Double) edge.get("distance_m")).isBetween(100.0, 200.0);
    }

    @Test
    void rebuildReplacesPreviousGraph() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 47.0005, -122.0);
        rebuild();
        assertThat(edgeCount("nearby")).isEqualTo(2);

        retire("Q1002");
        runId = runs.start("build-graph", null);
        GraphStats stats = rebuild();

        assertThat(stats.places()).isEqualTo(1);
        assertThat(kinds("Q1002")).isEmpty();
        assertThat(edgeCount("nearby")).isZero();
        assertThat(jdbc.sql("select distinct source_run_id from curated.item").query(Long.class).list())
                .containsExactly(runId);
    }

    @Test
    void edgesByTypeIsSortedByType() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 47.0005, -122.0);
        topic("Q2001");
        topic("Q2002");
        link("Q1001", "P361", "Q2002");
        link("Q1001", "P84", "Q2001");

        GraphStats stats = rebuild();

        assertThat(stats.edgesByType().keySet()).containsExactly("architect", "nearby", "part_of");
        assertThatThrownBy(() -> stats.edgesByType().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void selfLinkRowInStagingIsIgnored() {
        place("Q1001", 47.0, -122.0);
        link("Q1001", "P361", "Q1001"); // part of itself

        GraphStats stats = rebuild();

        assertThat(stats.places()).isEqualTo(1);
        assertThat(edgeCount("part_of")).isZero();
    }

    @Test
    void buildCopiesSummariesAndImagesForCuratedItems() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 48.0, -122.0);
        topic("Q2001");
        link("Q1001", "P84", "Q2001");
        fixtures.summary("Q1001", "", runId);
        fixtures.summary("Q2001", "", runId);
        fixtures.image("Q1001", "cc-by-sa-4.0", runId);

        GraphStats stats = rebuild();

        var summary = jdbc.sql("""
                select title, extract, source_url, revision_id, license from curated.item_summary where qid = 'Q1001'
                """).query().singleRow();
        assertThat(summary).containsEntry("title", "Title Q1001").containsEntry("extract", "Extract Q1001")
                .containsEntry("source_url", "https://en.wikipedia.org/wiki/Title_Q1001")
                .containsEntry("revision_id", 42L).containsEntry("license", "CC-BY-SA-4.0");
        var image = jdbc.sql("""
                select file_name, thumb_url, original_url, description_url, license_code, license_name, license_url,
                       attribution_required, artist, credit
                from curated.item_image where qid = 'Q1001'
                """).query().singleRow();
        assertThat(image).containsEntry("file_name", "Q1001.jpg")
                .containsEntry("thumb_url", "https://upload.example.org/thumb/Q1001.jpg")
                .containsEntry("original_url", "https://upload.example.org/Q1001.jpg")
                .containsEntry("description_url", "https://commons.example.org/File:Q1001.jpg")
                .containsEntry("license_code", "cc-by-sa-4.0").containsEntry("license_name", "Some license")
                .containsEntry("license_url", "https://example.org/license")
                .containsEntry("attribution_required", true).containsEntry("artist", "Jane Doe")
                .containsEntry("credit", "Own work");
        assertThat(jdbc.sql("select qid from curated.item_summary order by qid").query(String.class).list())
                .containsExactly("Q1001", "Q2001");
        assertThat(stats.summaries()).isEqualTo(2);
        assertThat(stats.images()).isEqualTo(1);
        assertThat(stats.placesWithSummary()).isEqualTo(1);
        assertThat(stats.placesWithImage()).isEqualTo(1);
        assertThat(stats.topicsWithSummary()).isEqualTo(1);
        assertThat(stats.topicsWithImage()).isZero();
    }

    @Test
    void enrichmentForNonCuratedQidIsNotCopied() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 48.0, -122.0);
        retire("Q1002");
        topic("Q2002"); // staged but linked from no current place
        fixtures.summary("Q1002", "", runId);
        fixtures.image("Q1002", "pd", runId);
        fixtures.summary("Q2002", "", runId);
        fixtures.image("Q2002", "pd", runId);

        GraphStats stats = rebuild();

        assertThat(jdbc.sql("select count(*) from curated.item_summary").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from curated.item_image").query(Integer.class).single()).isZero();
        assertThat(stats.summaries()).isZero();
        assertThat(stats.images()).isZero();
    }

    @Test
    void rebuildReplacesEnrichment() {
        place("Q1001", 47.0, -122.0);
        place("Q1002", 48.0, -122.0);
        fixtures.summary("Q1001", " v1", runId);
        fixtures.summary("Q1002", " v1", runId);
        fixtures.image("Q1002", "cc0", runId);
        rebuild();

        jdbc.sql("delete from staging.wikipedia_summary").update();
        fixtures.summary("Q1001", " v2", runId);
        retire("Q1002");
        runId = runs.start("build-graph", null);
        GraphStats stats = rebuild();

        assertThat(jdbc.sql("select qid || ':' || extract from curated.item_summary").query(String.class).list())
                .containsExactly("Q1001:Extract Q1001 v2");
        assertThat(jdbc.sql("select count(*) from curated.item_image").query(Integer.class).single()).isZero();
        assertThat(stats.summaries()).isEqualTo(1);
        assertThat(stats.images()).isZero();
    }
}
