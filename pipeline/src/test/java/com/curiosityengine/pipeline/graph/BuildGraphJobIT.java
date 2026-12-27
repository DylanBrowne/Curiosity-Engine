package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRun;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.run.RunStatus;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"curiosity.stories.approved-picker=test-model/1",
        "curiosity.suggestions.never.Q7001=an invented private home"})
class BuildGraphJobIT extends PostgresTestBase {

    @Autowired BuildGraphJob job;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    StagingFixtures fixtures;
    long ingestRun;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        ingestRun = runs.start("ingest-region", "graph-test");
        runs.succeed(ingestRun, RunCounts.ZERO);
    }

    /** Places far enough apart to have no nearby edges; they are all isolated. */
    private void places(int count) {
        for (int i = 0; i < count; i++) {
            fixtures.place("Q" + (5000 + i), 10.0 + i, 20.0, ingestRun);
        }
    }

    private int curatedPlaces() {
        return jdbc.sql("select count(*) from curated.item where kind = 'place'").query(Integer.class).single();
    }

    private Map<String, Boolean> results(long runId) {
        Map<String, Boolean> out = new TreeMap<>();
        jdbc.sql("select check_name, passed from ops.quality_check_result where run_id = :r")
                .param("r", runId)
                .query(rs -> {
                    out.put(rs.getString("check_name"), rs.getBoolean("passed"));
                });
        return out;
    }

    @Test
    void firstBuildPromotesAndRecordsChecks() {
        places(3);

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(curatedPlaces()).isEqualTo(3);
        PipelineRun run = runs.find(result.runId()).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(run.jobName()).isEqualTo("build-graph");
        assertThat(run.regionCode()).isNull();
        assertThat(results(result.runId())).containsOnlyKeys(
                "place_count_drop", "unresolved_link_ratio", "isolated_places", "hub_topics", "summary",
                "image_license_allowed", "enrichment_coverage", "osm_coverage", "reasons_coverage",
                "suggestion_count_drop", "suggestion_coverage", "suggestion_exceptions_found",
                "closed_places_due", "written_hooks");
        assertThat(result.checks()).extracting(QualityCheckResult::name).containsExactly(
                "place_count_drop", "unresolved_link_ratio", "isolated_places", "hub_topics", "summary",
                "image_license_allowed", "enrichment_coverage", "osm_coverage", "reasons_coverage",
                "suggestion_count_drop", "suggestion_coverage", "suggestion_exceptions_found",
                "closed_places_due", "written_hooks");
        String summary = jdbc.sql("select detail from ops.quality_check_result "
                + "where run_id = :r and check_name = 'summary'")
                .param("r", result.runId()).query(String.class).single();
        assertThat(summary).contains("places=3").contains("latestIngestRunId=" + ingestRun);
    }

    @Test
    void dropOver20PercentRollsBackAndKeepsPriorGraph() {
        places(10);
        job.run(false);
        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }

        BuildResult second = job.run(false);

        assertThat(second.promoted()).isFalse();
        assertThat(curatedPlaces()).isEqualTo(10);
        PipelineRun run = runs.find(second.runId()).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.errorMessage()).contains("place_count_drop");
        assertThat(results(second.runId())).containsEntry("place_count_drop", false);
        assertThat(results(second.runId())).hasSize(14);
    }

    @Test
    void acceptDropPromotesShrunkGraph() {
        places(10);
        job.run(false);
        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }

        BuildResult second = job.run(true);

        assertThat(second.promoted()).isTrue();
        assertThat(curatedPlaces()).isEqualTo(7);
        assertThat(runs.find(second.runId()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
    }

    @Test
    void buildThatLosesSuggestionsIsNotPromoted() {
        places(10);
        for (int i = 0; i < 10; i++) {
            fixtures.summary("Q" + (5000 + i), "", ingestRun);
            fixtures.image("Q" + (5000 + i), "pd", ingestRun);
        }
        job.run(false);
        List<String> before = curatedRows("suggestion");
        assertThat(before).hasSize(10);
        // The places stay, so only the suggestions drop.
        jdbc.sql("delete from staging.wikipedia_summary where qid in ('Q5000', 'Q5001', 'Q5002')").update();

        BuildResult second = job.run(false);

        assertThat(second.promoted()).isFalse();
        assertThat(curatedRows("suggestion")).isEqualTo(before);
        assertThat(runs.find(second.runId()).orElseThrow().errorMessage())
                .isEqualTo("blocked by: suggestion_count_drop");
    }

    /** As if the file had lost their lines: without their music, these places are ones that nobody has read. */
    @Test
    void unreadPlacesCountForTheDropGuard() {
        places(7);
        for (int i = 0; i < 7; i++) {
            fixtures.summary("Q" + (5000 + i), "", ingestRun);
        }
        for (String qid : List.of("Q6001", "Q6002", "Q6003")) {
            fixtures.place(qid, 30.0, 20.0, ingestRun);
            fixtures.summary(qid, "", ingestRun);
            fixtures.moment(qid, 1, "event", null, null, ingestRun);
        }
        job.run(false);
        assertThat(curatedRows("suggestion")).hasSize(10);
        jdbc.sql("delete from staging.music_moment").update();

        BuildResult second = job.run(false);

        assertThat(second.promoted()).isFalse();
        assertThat(runs.find(second.runId()).orElseThrow().errorMessage())
                .isEqualTo("blocked by: suggestion_count_drop");
    }

    @Test
    void failedBuildKeepsTheOldExceptions() {
        places(10);
        fixtures.place("Q7001", 30.0, 20.0, ingestRun);
        job.run(false);
        List<String> before = curatedRows("suggestion_exception");
        assertThat(before).hasSize(1);
        // A build that went through would no longer have the exception's place.
        fixtures.retire("Q7001");
        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }

        BuildResult second = job.run(false);

        assertThat(second.promoted()).isFalse();
        assertThat(curatedRows("suggestion_exception")).isEqualTo(before);
    }

    @Test
    void unresolvedRatioOver10PercentBlocks() {
        places(1);
        fixtures.topic("Q6001", ingestRun);
        fixtures.link("Q5000", "P84", "Q6001");
        fixtures.link("Q5000", "P149", "Q9999"); // unresolved: 1 of 2

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isFalse();
        assertThat(curatedPlaces()).isZero();
        assertThat(results(result.runId())).containsEntry("unresolved_link_ratio", false);
        assertThat(runs.find(result.runId()).orElseThrow().errorMessage()).contains("unresolved_link_ratio");
    }

    @Test
    void warningsDoNotBlock() {
        places(1); // one isolated place

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(results(result.runId())).containsEntry("isolated_places", false);
        assertThat(curatedPlaces()).isEqualTo(1);
    }

    @Test
    void hubTopicsWarnsWithTopOffenders() {
        fixtures.topic("Q6001", ingestRun);
        for (int i = 0; i < 201; i++) {
            fixtures.place("Q" + (8000 + i), 10.0 + i * 0.001, 20.0 + i * 0.5, ingestRun);
            fixtures.link("Q" + (8000 + i), "P84", "Q6001");
        }

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(results(result.runId())).containsEntry("hub_topics", false);
        String detail = result.checks().stream().filter(c -> c.name().equals("hub_topics")).findFirst()
                .orElseThrow().detail();
        assertThat(detail).contains("Q6001:201");
    }

    @Test
    void hubTopicsCountsDistinctLinkersNotEdges() {
        fixtures.topic("Q6002", ingestRun);
        for (int i = 0; i < 150; i++) { // 150 linkers x 2 edge types = 300 edges, still only 150 linkers
            String qid = "Q" + (8500 + i);
            fixtures.place(qid, 10.0 + i * 0.001, 20.0 + i * 0.5, ingestRun);
            fixtures.link(qid, "P84", "Q6002");
            fixtures.link(qid, "P170", "Q6002");
        }

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(results(result.runId())).containsEntry("hub_topics", true);
    }

    private List<String> curatedRows(String table) {
        return jdbc.sql("select row_to_json(t)::text from curated." + table + " t order by qid")
                .query(String.class).list();
    }

    @Test
    void disallowedImagePlantedInStagingBlocksBuild() {
        places(3);
        fixtures.summary("Q5000", "", ingestRun);
        fixtures.image("Q5000", "cc-by-sa-4.0", ingestRun);
        BuildResult first = job.run(false);
        assertThat(first.promoted()).isTrue();
        List<String> summariesBefore = curatedRows("item_summary");
        List<String> imagesBefore = curatedRows("item_image");
        assertThat(summariesBefore).hasSize(1);
        assertThat(imagesBefore).hasSize(1);

        // Bypass the enrich job's rules: a non-allow-listed license lands directly in staging.
        fixtures.image("Q5001", "cc-by-nc-2.0", ingestRun);
        fixtures.summary("Q5001", "", ingestRun);

        BuildResult second = job.run(false);

        assertThat(second.promoted()).isFalse();
        PipelineRun run = runs.find(second.runId()).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.errorMessage()).contains("image_license_allowed");
        assertThat(results(second.runId())).containsEntry("image_license_allowed", false);
        String detail = second.checks().stream().filter(c -> c.name().equals("image_license_allowed"))
                .findFirst().orElseThrow().detail();
        assertThat(detail).contains("Q5001").doesNotContain("Q5000");
        assertThat(curatedRows("item_summary")).isEqualTo(summariesBefore);
        assertThat(curatedRows("item_image")).isEqualTo(imagesBefore);
    }

    @Test
    void coverageReportedInChecks() {
        places(4);
        fixtures.topic("Q6001", ingestRun);
        fixtures.link("Q5000", "P84", "Q6001");
        fixtures.summary("Q5000", "", ingestRun);
        fixtures.summary("Q5001", "", ingestRun);
        fixtures.summary("Q6001", "", ingestRun);
        fixtures.image("Q5000", "pd", ingestRun);

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(results(result.runId())).containsEntry("enrichment_coverage", true)
                .containsEntry("image_license_allowed", true);
        String detail = jdbc.sql("""
                select detail from ops.quality_check_result where run_id = :r and check_name = 'enrichment_coverage'
                """).param("r", result.runId()).query(String.class).single();
        assertThat(detail).isEqualTo(
                "places: summary=2/4 (50.0%) image=1/4 (25.0%); topics: summary=1/1 (100.0%) image=0/1 (0.0%)");
    }

    @Test
    void osmCoverageIsRecorded() {
        places(4);
        long extract = fixtures.osmExtract("graph-test", "2026-12-01", ingestRun);
        fixtures.osmFeature("w1", "MULTIPOLYGON(((20 10,20.001 10,20.001 10.001,20 10)))", extract, ingestRun);
        fixtures.osmFeature("n2", "POINT(20 11)", extract, ingestRun);
        fixtures.osmFeature("w3", "LINESTRING(20 12,20.001 12)", extract, ingestRun);
        jdbc.sql("update staging.osm_feature set website = 'https://example.org' where feature_id in ('n2', 'w3')")
                .update();
        fixtures.osmLink("Q5000", "w1", true, ingestRun);
        fixtures.osmLink("Q5001", "n2", true, ingestRun);
        fixtures.osmLink("Q5002", "w3", true, ingestRun);
        fixtures.heldBackOsmLink("Q5003", "w1", ingestRun);
        fixtures.visitCheck("Q5001", "names_fit");
        fixtures.visitCheck("Q5002", "confirmed");

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(jdbc.sql("""
                select severity, passed, detail from ops.quality_check_result
                where run_id = :r and check_name = 'osm_coverage'
                """).param("r", result.runId()).query().singleRow())
                .containsEntry("severity", "INFO").containsEntry("passed", true)
                .containsEntry("detail", "places: link=3/4 (75.0%) outline=1/4 (25.0%) visit_info=2/4 (50.0%)");
    }

    @Test
    void reasonsCoverageIsRecorded() {
        places(4);
        fixtures.topic("Q6001", ingestRun);
        fixtures.wikipediaTitle("Q6001", "Title Q6001"); // an artist people know, so both places get a hook
        fixtures.moment("Q5000", 1, "release", "mbid-a", "Q6001", ingestRun);
        fixtures.moment("Q5000", 2, "session", "mbid-b", null, ingestRun);
        fixtures.moment("Q5001", 1, "event", null, null, ingestRun);
        fixtures.moment("Q5001", 2, "release", "mbid-a", "Q6001", ingestRun);
        fixtures.moment("Q5002", 1, "event", null, null, ingestRun); // a moment, but no hook
        fixtures.topic("Q6002", ingestRun); // a topic without books
        fixtures.link("Q5000", "P84", "Q6001");
        fixtures.link("Q5000", "P149", "Q6002");
        fixtures.book("OL1W", ingestRun);
        fixtures.book("OL2W", ingestRun);
        fixtures.bookLink("Q5002", "OL1W", "about_place", 1);
        fixtures.bookLink("Q5002", "OL2W", "about_place", 2); // a place with two books counts once
        fixtures.bookLink("Q6001", "OL2W", "written_by", 1);

        BuildResult result = job.run(false);

        assertThat(result.promoted()).isTrue();
        assertThat(jdbc.sql("""
                select severity, passed, detail from ops.quality_check_result
                where run_id = :r and check_name = 'reasons_coverage'
                """).param("r", result.runId()).query().singleRow())
                .containsEntry("severity", "INFO").containsEntry("passed", true)
                .containsEntry("detail",
                        "places: moments=3/4 (75.0%) hook=2/4 (50.0%) (music=2, history=0, written=0) books=1/4 (25.0%);"
                        + " topics: books=1/2 (50.0%); stories left out: unapproved=0 stale=0");
    }

    @Test
    void placeLinkedOnlyToAnArtistIsNotIsolated() {
        places(1);
        fixtures.topic("Q6001", ingestRun);
        fixtures.artistMoment("Q5000", "Q6001", ingestRun);

        BuildResult result = job.run(false);

        assertThat(results(result.runId())).containsEntry("isolated_places", true);
    }

    @Test
    void blockedBuildKeepsTheOsmLayer() {
        places(10);
        long extract = fixtures.osmExtract("graph-test", "2026-12-01", ingestRun);
        fixtures.osmFeature("n1", "POINT(20 10)", extract, ingestRun);
        fixtures.osmFeature("n2", "POINT(20 11)", extract, ingestRun);
        fixtures.osmLink("Q5000", "n1", true, ingestRun);
        fixtures.osmLink("Q5001", "n1", true, ingestRun);
        job.run(false);
        List<String> before = curatedOsmRows();
        assertThat(before).as("one feature, two links and one snapshot").hasSize(4);

        // The blocked build deletes Q5000's link with its place, and would bring a new main feature for Q5001.
        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }
        jdbc.sql("update staging.osm_link set feature_id = 'n2' where qid = 'Q5001'").update();
        fixtures.osmExtract("graph-test", "2026-12-08", ingestRun);
        BuildResult blocked = job.run(false);

        assertThat(blocked.promoted()).isFalse();
        assertThat(curatedOsmRows()).isEqualTo(before);
    }

    @Test
    void blockedBuildKeepsTheMusicAndBookLayers() {
        places(10);
        fixtures.topic("Q6001", ingestRun);
        fixtures.wikipediaTitle("Q6001", "Title Q6001");
        fixtures.artistMoment("Q5000", "Q6001", ingestRun);
        fixtures.venueEnd("Q5001", "1968", ingestRun); // another place: a closed one gets no hook
        fixtures.book("OL1W", ingestRun);
        fixtures.bookLink("Q5000", "OL1W", "about_place", 1);
        job.run(false);
        List<String> before = curatedMusicAndBookRows();
        assertThat(before).as("a moment, a closing date, a hook, an edge, a book and its link").hasSize(6);

        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }
        jdbc.sql("update staging.music_moment set text = 'Changed.'").update();
        jdbc.sql("update staging.venue_end set ended_on = '1968-08'").update();
        jdbc.sql("update staging.book set title = 'Changed'").update();
        fixtures.bookLink("Q5005", "OL1W", "about_place", 1);
        BuildResult blocked = job.run(false);

        assertThat(blocked.promoted()).isFalse();
        assertThat(curatedMusicAndBookRows()).isEqualTo(before);
    }

    private List<String> curatedMusicAndBookRows() {
        return jdbc.sql("""
                select m::text from curated.music_moment m
                union all select v::text from curated.venue_end v
                union all select h::text from curated.place_hook h
                union all select e::text from curated.edge e where e.edge_type = 'recorded_here'
                union all select b::text from curated.book b
                union all select l::text from curated.book_link l
                order by 1
                """).query(String.class).list();
    }

    @Test
    void blockedBuildKeepsTheHistoryLayer() {
        places(10);
        fixtures.summary("Q5005", ". A ship sank here.", ingestRun);
        fixtures.image("Q5005", "pd", ingestRun); // a summary and a picture make the place one to suggest
        fixtures.storyHook("Q5005", "A ship sank here.", "test-model", 1, ingestRun);
        job.run(false);
        List<String> before = curatedHistoryRows();
        assertThat(before).as("a story hook and the main hook from it").hasSize(2);

        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (5000 + i));
        }
        jdbc.sql("update staging.story_hook set sentence = 'Extract Q5005.'").update(); // also in the summary
        BuildResult blocked = job.run(false);

        assertThat(blocked.promoted()).isFalse();
        assertThat(curatedHistoryRows()).isEqualTo(before);
    }

    private List<String> curatedHistoryRows() {
        return jdbc.sql("""
                select s::text from curated.story_hook s
                union all select h::text from curated.place_hook h where h.kind = 'history'
                order by 1
                """).query(String.class).list();
    }

    @Test
    void failedOsmCopyKeepsTheGraphAndIsNotQuotedInTheRunLog() {
        places(2);
        long extract = fixtures.osmExtract("graph-test", "2026-12-01", ingestRun);
        fixtures.osmFeature("n1", "POINT(20 10)", extract, ingestRun);
        fixtures.osmLink("Q5000", "n1", true, ingestRun);
        job.run(false);
        List<String> osmBefore = curatedOsmRows();
        assertThat(osmBefore).as("one feature, one link and one snapshot").hasSize(3);
        fixtures.place("Q5002", 12.0, 20.0, ingestRun);
        jdbc.sql("update staging.osm_feature set name = 'Invented Secret' where feature_id = 'n1'").update();

        // Postgres quotes the whole row when it breaks a check. The table is shared, so the check has to go again.
        jdbc.sql("""
                alter table curated.osm_feature add constraint it_curated_refused_name
                    check (name <> 'Invented Secret')""").update();
        try {
            assertThatThrownBy(() -> job.run(false))
                    .isInstanceOf(IllegalStateException.class)
                    .cause().as("there was something to leak")
                    .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("Invented Secret");
        } finally {
            jdbc.sql("alter table curated.osm_feature drop constraint it_curated_refused_name").update();
        }

        assertThat(jdbc.sql("""
                select status, error_message from ops.pipeline_runs
                where job_name = 'build-graph' order by id desc limit 1
                """).query().singleRow())
                .containsEntry("status", "FAILED")
                .containsEntry("error_message", "java.lang.IllegalStateException: copying the OpenStreetMap layer"
                        + " failed (DataIntegrityViolationException); the log has the details");
        assertThat(curatedPlaces()).as("without the place added since").isEqualTo(2);
        assertThat(curatedOsmRows()).isEqualTo(osmBefore);
    }

    private List<String> curatedOsmRows() {
        return jdbc.sql("""
                select f::text from curated.osm_feature f
                union all select l::text from curated.osm_link l
                union all select e::text from curated.osm_extract e
                order by 1
                """).query(String.class).list();
    }
}
