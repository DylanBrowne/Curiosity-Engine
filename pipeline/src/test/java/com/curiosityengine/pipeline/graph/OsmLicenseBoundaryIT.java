package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guards ADR 0004: OpenStreetMap data stays in the {@code osm_*} tables. One value of it in another
 * curated table would put that whole table under the ODbL, and nothing would look broken.
 */
class OsmLicenseBoundaryIT extends PostgresTestBase {

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private StagingFixtures fixtures;
    private long runId;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    @Test
    void nonOsmCuratedTablesAreIdenticalWithAndWithoutOsm() {
        stageWikidataPlaces();
        stageOsmDataThatDiffers();
        rebuild();
        SortedMap<String, List<String>> withOsm = nonOsmTables();
        assertThat(osmLinks()).as("links in the build with OpenStreetMap data").isEqualTo(3);

        jdbc.sql("delete from staging.osm_link").update();
        jdbc.sql("delete from staging.osm_feature").update();
        jdbc.sql("delete from staging.osm_extract").update();
        rebuild();
        SortedMap<String, List<String>> withoutOsm = nonOsmTables();
        assertThat(osmLinks()).as("links in the build without OpenStreetMap data").isZero();

        assertThat(withOsm).containsKeys("item", "edge", "item_summary", "item_image");
        assertThat(withOsm).allSatisfy((table, rows) ->
                assertThat(rows).as("rows of %s: comparing an empty table proves nothing", table).isNotEmpty());
        assertThat(withOsm).isEqualTo(withoutOsm);
    }

    /**
     * Two places about 110 m apart, so they are neighbors, and a topic. Q9101 has no description, Wikipedia
     * title, summary or image, so a value taken from OpenStreetMap only to fill a gap would show as well.
     */
    private void stageWikidataPlaces() {
        fixtures.place("Q9101", 47.6, -122.3, runId);
        fixtures.place("Q9102", 47.601, -122.3, runId);
        fixtures.topic("Q9103", runId);
        fixtures.link("Q9101", "P84", "Q9103");
        fixtures.wikipediaTitle("Q9102", "Title Q9102");
        fixtures.summary("Q9102", "", runId);
        fixtures.image("Q9102", "cc-by-sa-4.0", runId);
    }

    /** The main features are about 5 km from their places, one north and one south, with names and a website. */
    private void stageOsmDataThatDiffers() {
        long extract = fixtures.osmExtract("osm-boundary-test", "2026-12-01", runId);
        fixtures.osmFeature("n9101", "POINT(-122.3 47.645)", extract, runId);
        fixtures.osmFeature("w9102", "MULTIPOLYGON(((-122.3 47.555,-122.299 47.555,-122.299 47.556,-122.3 47.555)))",
                extract, runId);
        jdbc.sql("""
                update staging.osm_feature
                set opening_hours = 'Mo-Fr 09:00-17:00', website = 'https://osm.example.org/' || feature_id,
                    wheelchair = 'yes', addr_street = 'Made-up Street', addr_city = 'Nowhere'
                """).update();
        fixtures.osmLink("Q9101", "n9101", true, runId);
        fixtures.osmLink("Q9101", "w9102", false, runId);
        fixtures.osmLink("Q9102", "w9102", true, runId);
    }

    /** Both builds use the same run ID, because every item records it. */
    private void rebuild() {
        tx.executeWithoutResult(status -> builder.rebuild(runId));
    }

    private int osmLinks() {
        return jdbc.sql("select count(*) from curated.osm_link").query(Integer.class).single();
    }

    /** The rows of every curated table outside the OpenStreetMap layer, whole and sorted, by table name. */
    private SortedMap<String, List<String>> nonOsmTables() {
        SortedMap<String, List<String>> tables = new TreeMap<>();
        for (String table : jdbc.sql("""
                select table_name from information_schema.tables
                where table_schema = 'curated' and left(table_name, 4) <> 'osm_'
                """).query(String.class).list()) {
            tables.put(table, jdbc.sql("select whole_row::text from curated.\"" + table + "\" whole_row order by 1")
                    .query(String.class).list());
        }
        return tables;
    }
}
