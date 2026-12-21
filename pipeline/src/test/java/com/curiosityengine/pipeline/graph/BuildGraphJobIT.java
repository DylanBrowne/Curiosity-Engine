package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRun;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.run.RunStatus;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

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
                "place_count_drop", "unresolved_link_ratio", "isolated_places", "hub_topics", "summary");
        assertThat(result.checks()).hasSize(5);
        String summary = jdbc.sql("select detail from ops.quality_check_result where run_id = :r and check_name = 'summary'")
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
        assertThat(results(second.runId())).hasSize(5);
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
}
