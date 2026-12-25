package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because the order of the two builders' steps matters. */
class OsmLayerBuilderIT extends PostgresTestBase {

    private static final String REGION = "osm-layer-test";
    private static final String AREA =
            "MULTIPOLYGON(((-122.31 47.6,-122.3 47.6,-122.3 47.61,-122.31 47.61,-122.31 47.6)))";
    private static final String LINE = "LINESTRING(-122.31 47.6,-122.3 47.61)";
    private static final String POINT = "POINT(-122.3 47.6)";

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private StagingFixtures fixtures;
    private long runId;
    private long olderExtract;
    private long currentExtract;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    @Test
    void copiesShownLinksAndFeatures() {
        stageExtracts();
        place("Q1");
        place("Q2");
        feature("w10", AREA);
        feature("r20", null);
        jdbc.sql("""
                update staging.osm_feature
                set opening_hours = 'Mo-Fr 09:00-17:00', website = 'https://example.org/lib', wheelchair = 'limited',
                    addr_housenumber = '12', addr_street = 'Made-up Street', addr_unit = 'B', addr_city = 'Nowhere',
                    addr_state = 'WA', addr_postcode = '00000'
                where feature_id = 'w10'
                """).update();
        fixtures.osmLink("Q1", "w10", true, runId);
        fixtures.osmLink("Q1", "r20", false, runId);
        fixtures.osmLink("Q2", "w10", true, runId); // the main feature of two places
        jdbc.sql("""
                update staging.osm_link set found_by = array['wikidata_claim'], distance_m = null
                where feature_id = 'r20'
                """).update();

        OsmStats stats = rebuild();

        assertThat(rows("""
                select concat_ws('|', feature_id, osm_type, osm_id, version, name, opening_hours, website, wheelchair,
                                 addr_housenumber, addr_street, addr_unit, addr_city, addr_state, addr_postcode)
                from curated.osm_feature""")).containsExactlyInAnyOrder(
                "w10|way|10|3|OSM name w10|Mo-Fr 09:00-17:00|https://example.org/lib|limited"
                        + "|12|Made-up Street|B|Nowhere|WA|00000",
                "r20|relation|20|3|OSM name r20");
        assertThat(rows("""
                select concat_ws('|', feature_id, coalesce(ST_AsText(geom), 'no shape'), ST_SRID(geom), license,
                                 extract_id = %d)
                from curated.osm_feature""".formatted(olderExtract))).containsExactlyInAnyOrder(
                "w10|" + AREA + "|4326|ODbL-1.0|t",
                "r20|no shape|ODbL-1.0|t");
        assertThat(rows("""
                select concat_ws('|', qid, feature_id, found_by, is_main, coalesce(distance_m::text, 'no distance'),
                                 license)
                from curated.osm_link""")).containsExactlyInAnyOrder(
                "Q1|w10|{osm_tag}|t|12.5|ODbL-1.0",
                "Q1|r20|{wikidata_claim}|f|no distance|ODbL-1.0",
                "Q2|w10|{osm_tag}|t|12.5|ODbL-1.0");
        assertThat(rows("""
                select concat_ws('|', region_code, extract_id = %d, source_url,
                                 snapshot_at = '2026-12-08T21:00:00Z', license)
                from curated.osm_extract""".formatted(currentExtract))).containsExactly(
                REGION + "|t|https://download.example.org/osm-layer-test-2026-12-08.osm.pbf|t|ODbL-1.0");
        assertThat(stats).as("both places count, though they share one feature").isEqualTo(new OsmStats(2, 2, 2));
    }

    @Test
    void heldBackLinksAreNotCopied() {
        stageExtracts();
        place("Q1");
        place("Q2");
        place("Q3");
        feature("w10", AREA);
        feature("w20", AREA);
        feature("w30", AREA);
        fixtures.osmLink("Q1", "w10", true, runId);
        fixtures.heldBackOsmLink("Q1", "w20", runId);
        fixtures.heldBackOsmLink("Q2", "w10", runId); // the feature is shown, but not for this place
        fixtures.heldBackOsmLink("Q3", "w30", runId);

        OsmStats stats = rebuild();

        assertThat(links()).containsExactly("Q1-w10");
        assertThat(featureIds()).containsExactly("w10");
        assertThat(stats).isEqualTo(new OsmStats(1, 1, 0));
    }

    @Test
    void retiredPlacesGetNoOsmData() {
        stageExtracts();
        place("Q1");
        place("Q2");
        place("Q3");
        feature("w10", AREA);
        feature("w20", AREA);
        feature("w30", AREA);
        fixtures.osmLink("Q1", "w10", true, runId);
        fixtures.osmLink("Q2", "w10", true, runId);
        fixtures.osmLink("Q2", "w20", false, runId);
        fixtures.osmLink("Q3", "w30", true, runId);
        // Staging keeps their links until the next enrich-osm run.
        fixtures.retire("Q2");
        fixtures.retire("Q3");
        // Q3 is still in the graph, but as a topic, and topics get no OpenStreetMap data.
        fixtures.topic("Q3", runId);
        fixtures.link("Q1", "P361", "Q3");

        OsmStats stats = rebuild();

        assertThat(rows("select kind from curated.item where qid = 'Q3'")).containsExactly("topic");
        assertThat(links()).containsExactly("Q1-w10");
        assertThat(featureIds()).containsExactly("w10");
        assertThat(stats).isEqualTo(new OsmStats(1, 1, 0));
    }

    @Test
    void rebuildReplacesTheOsmLayer() {
        stageExtracts();
        place("Q1");
        place("Q2");
        feature("w10", AREA);
        feature("w20", AREA);
        feature("w30", AREA);
        fixtures.osmLink("Q1", "w10", true, runId);
        fixtures.osmLink("Q1", "w20", false, runId);
        fixtures.osmLink("Q2", "w30", true, runId);
        rebuild();
        assertThat(links()).containsExactly("Q1-w10", "Q1-w20", "Q2-w30");

        jdbc.sql("update staging.osm_link set is_main = not is_main where qid = 'Q1'").update();
        jdbc.sql("update staging.osm_feature set name = 'Renamed' where feature_id = 'w20'").update();
        fixtures.retire("Q2");
        long newest = fixtures.osmExtract(REGION, "2026-12-15", runId);
        OsmStats stats = rebuild();

        assertThat(rows("select qid || '-' || feature_id || '-' || is_main from curated.osm_link order by 1"))
                .containsExactly("Q1-w10-false", "Q1-w20-true");
        assertThat(rows("select feature_id || ' ' || name from curated.osm_feature order by 1"))
                .containsExactly("w10 OSM name w10", "w20 Renamed");
        assertThat(rows("select extract_id::text from curated.osm_extract")).containsExactly("" + newest);
        assertThat(stats).isEqualTo(new OsmStats(1, 1, 0));
    }

    @Test
    void buildWorksWithoutAnyOsmData() {
        place("Q1");

        OsmStats stats = rebuild();

        assertThat(rows("select qid from curated.item")).containsExactly("Q1");
        assertThat(links()).isEmpty();
        assertThat(featureIds()).isEmpty();
        assertThat(rows("select region_code from curated.osm_extract")).isEmpty();
        assertThat(stats).isEqualTo(new OsmStats(0, 0, 0));
    }

    @Test
    void osmUrlPointsAtTheFeature() {
        stageExtracts();
        place("Q1");
        for (String featureId : List.of("n123", "w123", "r123")) {
            feature(featureId, null);
            fixtures.osmLink("Q1", featureId, false, runId);
        }

        rebuild();

        assertThat(rows("select feature_id || ' ' || osm_url from curated.osm_feature")).containsExactlyInAnyOrder(
                "n123 https://www.openstreetmap.org/node/123",
                "w123 https://www.openstreetmap.org/way/123",
                "r123 https://www.openstreetmap.org/relation/123");
    }

    @Test
    void outlineCountsOnlyIfTheMainFeatureIsAnArea() {
        stageExtracts();
        feature("w1", AREA);
        feature("w2", LINE);
        feature("n3", POINT);
        feature("r4", null);
        placeWithMain("Q1", "w1");
        placeWithMain("Q2", "w2");
        placeWithMain("Q3", "n3");
        placeWithMain("Q4", "r4");
        fixtures.osmLink("Q3", "w1", false, runId); // an area, but not the main feature

        assertThat(rebuild()).isEqualTo(new OsmStats(4, 1, 0));
    }

    @Test
    void visitInfoCountsAnyFieldOfTheMainFeature() {
        stageExtracts();
        List<String> assignments = List.of("opening_hours = '24/7'", "website = 'https://example.org'",
                "wheelchair = 'no'", "addr_housenumber = '12'", "addr_street = 'Made-up Street'", "addr_unit = 'B'",
                "addr_city = 'Nowhere'", "addr_state = 'WA'", "addr_postcode = '00000'");
        for (int i = 1; i <= assignments.size(); i++) {
            feature("n" + i, POINT);
            jdbc.sql("update staging.osm_feature set " + assignments.get(i - 1) + " where feature_id = :f")
                    .param("f", "n" + i).update();
            placeWithMain("Q" + i, "n" + i);
        }
        feature("n100", POINT);
        placeWithMain("Q100", "n100"); // a name is not visit info
        fixtures.osmLink("Q100", "n1", false, runId); // opening hours, but not on the main feature

        assertThat(rebuild()).isEqualTo(new OsmStats(10, 0, 9));
    }

    @Test
    void tablesRejectRowsThatBreakTheRules() {
        stageExtracts();
        place("Q1");
        feature("w10", AREA);
        feature("w20", AREA);
        fixtures.osmLink("Q1", "w10", true, runId);
        fixtures.osmLink("Q1", "w20", false, runId);
        rebuild();

        assertRejected("update curated.osm_feature set osm_url = 'https://example.org/way/10'", "osm_url_check");
        assertRejected("update curated.osm_feature set license = 'CC0-1.0'", "osm_feature_license_check");
        assertRejected("update curated.osm_link set license = 'CC0-1.0'", "osm_link_license_check");
        assertRejected("update curated.osm_extract set license = 'CC0-1.0'", "osm_extract_license_check");
        assertRejected("update curated.osm_link set is_main = true", "osm_link_one_main");
        assertRejected("update curated.osm_link set show_visit = true where not is_main", "osm_link_shows_main_only");
    }

    private void assertRejected(String sql, String constraint) {
        assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql)
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    /** The features come from an older snapshot than the region's current one, as they do if they did not change. */
    private void stageExtracts() {
        olderExtract = fixtures.osmExtract(REGION, "2026-12-01", runId);
        currentExtract = fixtures.osmExtract(REGION, "2026-12-08", runId);
    }

    private void place(String qid) {
        fixtures.place(qid, 47.6, -122.3, runId);
    }

    private void feature(String featureId, String wkt) {
        fixtures.osmFeature(featureId, wkt, olderExtract, runId);
    }

    private void placeWithMain(String qid, String featureId) {
        place(qid);
        fixtures.osmLink(qid, featureId, true, runId);
    }

    private OsmStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId)).osm();
    }

    private List<String> links() {
        return rows("select qid || '-' || feature_id from curated.osm_link order by 1");
    }

    private List<String> featureIds() {
        return rows("select feature_id from curated.osm_feature order by 1");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
