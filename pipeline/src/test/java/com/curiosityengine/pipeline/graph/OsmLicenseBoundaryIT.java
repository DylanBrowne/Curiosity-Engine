package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.raw.RawOsmRepository;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guards ADR 0004: OpenStreetMap data stays in the {@code osm_*} tables. One value of it in another
 * curated table would put that whole table under the ODbL, and nothing would look broken.
 */
@TestPropertySource(properties = {"curiosity.stories.approved-picker=test-model/1",
        "curiosity.suggestions.never.Q9101=an invented private home"})
class OsmLicenseBoundaryIT extends PostgresTestBase {

    /** The region that {@link StagingFixtures#place} uses, so a value found through the region shows too. */
    private static final String REGION = "graph-test";

    @Autowired GraphBuilder builder;
    @Autowired RawOsmRepository raw;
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
        storeOsmDataThatDiffers();
        rebuild();
        SortedMap<String, List<String>> withOsm = nonOsmTables();
        assertThat(osmLinks()).as("links in the build with OpenStreetMap data").isEqualTo(5);

        removeOsmData();
        rebuild();
        SortedMap<String, List<String>> withoutOsm = nonOsmTables();
        assertThat(osmLinks()).as("links in the build without OpenStreetMap data").isZero();

        assertThat(withOsm).containsKeys("item", "edge", "item_summary", "item_image");
        assertThat(withOsm).allSatisfy((table, rows) ->
                assertThat(rows).as("rows of %s: comparing an empty table proves nothing", table).isNotEmpty());
        assertThat(withOsm).isEqualTo(withoutOsm);
    }

    /**
     * Places about 110 m apart, so they are neighbors, and a topic. Q9101 has no description, Wikipedia
     * title, summary, image, music, history hook or book, so a value that only fills a gap would show. Q9102 has them
     * all, so a value that is changed would show. Q9106 can be suggested, which Q9102 cannot, because it has closed.
     */
    private void stageWikidataPlaces() {
        fixtures.place("Q9101", 47.6, -122.3, runId);
        fixtures.place("Q9102", 47.601, -122.3, runId);
        fixtures.topic("Q9103", runId);
        fixtures.link("Q9101", "P84", "Q9103");
        fixtures.wikipediaTitle("Q9103", "Title Q9103"); // an artist people know, so Q9106 gets a hook
        jdbc.sql("update staging.place set description = 'invented place' where qid = 'Q9102'").update();
        fixtures.wikipediaTitle("Q9102", "Title Q9102");
        fixtures.summary("Q9102", "", runId);
        fixtures.storyHook("Q9102", "Extract Q9102", "test-model", 1, runId);
        fixtures.image("Q9102", "cc-by-sa-4.0", runId);
        fixtures.artistMoment("Q9102", "Q9103", runId);
        fixtures.venueEnd("Q9102", "1968", runId);
        fixtures.book("OL1W", runId);
        fixtures.bookLink("Q9102", "OL1W", "about_place", 1);
        fixtures.bookLink("Q9103", "OL1W", "written_by", 1);
        fixtures.place("Q9106", 47.602, -122.3, runId);
        fixtures.summary("Q9106", "", runId);
        fixtures.image("Q9106", "cc-by-sa-4.0", runId);
        fixtures.artistMoment("Q9106", "Q9103", runId);
    }

    /**
     * One row or more in every table outside {@code curated} that holds OpenStreetMap data or something computed
     * with it, because a leak could start from any of them. Q9101 and Q9102 have rows of most kinds. Q9106, the only
     * place that is suggested, has a main feature with visit info, which the name check rejected and reported, so a
     * leak that drops the place or changes it for any of that would show.
     */
    private void storeOsmDataThatDiffers() {
        long extract = fixtures.osmExtract(REGION, "2026-12-01", runId);
        // Q9101's main feature is 5 km north of it. Q9102's is an outline about 45 m from Q9101, closer than the
        // point of Q9102. So the distance between the places changes if either is used, also if only the smaller
        // of two distances is taken.
        fixtures.osmFeature("n9101", "POINT(-122.3 47.645)", extract, runId);
        fixtures.osmFeature("w9104",
                "MULTIPOLYGON(((-122.3 47.6004,-122.299 47.6004,-122.299 47.6005,-122.3 47.6004)))", extract, runId);
        fixtures.osmLink("Q9101", "n9101", true, runId);
        fixtures.osmLink("Q9102", "w9104", true, runId);
        fixtures.osmFeature("n9106", "POINT(-122.3 47.602)", extract, runId);
        fixtures.osmLink("Q9106", "n9106", true, runId);
        fixtures.visitCheck("Q9106", "rejected");
        jdbc.sql("""
                insert into ops.osm_finding (run_id, qid, feature_id, kind, detail)
                values (:r, 'Q9106', 'n9106', 'name_mismatch', 'invented finding')
                """).param("r", runId).update();
        // Shown, but not the main feature.
        fixtures.osmFeature("w9102", "MULTIPOLYGON(((-122.3 47.555,-122.299 47.555,-122.299 47.556,-122.3 47.555)))",
                extract, runId);
        fixtures.osmLink("Q9101", "w9102", false, runId);
        fixtures.osmLink("Q9102", "w9102", false, runId);
        // Held back: that a link is doubtful is computed with OpenStreetMap, so it may not change a place either.
        fixtures.osmFeature("n9105", "POINT(-122.3 47.8)", extract, runId);
        fixtures.heldBackOsmLink("Q9101", "n9105", runId);
        fixtures.heldBackOsmLink("Q9102", "n9105", runId);
        jdbc.sql("""
                update staging.osm_feature
                set opening_hours = 'Mo-Fr 09:00-17:00', website = 'https://osm.example.org/' || feature_id,
                    wheelchair = 'yes', addr_street = 'Made-up Street', addr_city = 'Nowhere'
                """).update();
        jdbc.sql("update staging.osm_link set found_by = array['wikidata_claim', 'osm_tag']").update();
        // The findings and the raw features, which the build has no reason to read.
        jdbc.sql("""
                insert into ops.osm_finding (run_id, qid, feature_id, kind, detail)
                select :r, qid, feature_id, held_back_reason, 'invented finding'
                from staging.osm_link where held_back_reason is not null
                """).param("r", runId).update();
        storeRaw("n9101", "Q9101", extract);
        storeRaw("w9104", "Q9102", extract);
    }

    private void storeRaw(String featureId, String qid, long extract) {
        String payload = """
                {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.3,47.645]},
                 "properties":{"@version":3,"name":"OSM name %s","wikidata":"%s"}}""".formatted(featureId, qid);
        boolean stored = raw.insertIfChanged(featureId, payload, extract,
                URI.create("https://download.example.org/invented.osm.pbf"), Instant.parse("2026-12-01T21:00:00Z"),
                runId);
        assertThat(stored).as("raw row of %s", featureId).isTrue();
    }

    /**
     * Removes what {@link #storeOsmDataThatDiffers} stored. Only the {@code raw.osm_extract} row stays: the
     * curated rows of the first build still reference it. So this test would miss a value read straight from it.
     */
    private void removeOsmData() {
        jdbc.sql("delete from staging.osm_link").update();
        jdbc.sql("delete from staging.osm_feature").update();
        jdbc.sql("delete from staging.osm_extract").update();
        jdbc.sql("delete from ops.osm_finding where run_id = :r").param("r", runId).update();
        jdbc.sql("delete from raw.osm_feature where run_id = :r").param("r", runId).update();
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
