package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class OsmFindingRepositoryIT extends PostgresTestBase {

    @Autowired OsmFindingRepository repo;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private long runId;

    @BeforeEach
    void setUp() {
        runId = runs.start("enrich-osm", null);
    }

    @Test
    void storesEveryKindOfFinding() {
        // The place and the feature are in no other table: a finding stays readable after both are gone.
        repo.saveAll(runId, Arrays.stream(FindingKind.values())
                .map(kind -> new OsmFinding(new LinkKey("Q1", "w10"), kind, "about " + kind.dbValue()))
                .toList());

        assertThat(jdbc.sql("""
                select concat_ws('|', qid, feature_id, kind, detail, license) from ops.osm_finding
                where run_id = :run""").param("run", runId).query(String.class).list())
                .containsExactlyInAnyOrder(
                        "Q1|w10|id_disagreement|about id_disagreement|ODbL-1.0",
                        "Q1|w10|too_far|about too_far|ODbL-1.0",
                        "Q1|w10|point_outside_outline|about point_outside_outline|ODbL-1.0",
                        "Q1|w10|different_feature|about different_feature|ODbL-1.0",
                        "Q1|w10|claim_not_found|about claim_not_found|ODbL-1.0",
                        "Q1|w10|name_mismatch|about name_mismatch|ODbL-1.0");
    }

    @Test
    void storesNoneOrMoreThanOneBatch() {
        repo.saveAll(runId, List.of());
        assertThat(count()).isZero();

        repo.saveAll(runId, IntStream.rangeClosed(1, 501)
                .mapToObj(i -> new OsmFinding(new LinkKey("Q" + i, "w10"), FindingKind.TOO_FAR, "far"))
                .toList());
        assertThat(count()).isEqualTo(501);
    }

    private int count() {
        return jdbc.sql("select count(*) from ops.osm_finding where run_id = :run").param("run", runId)
                .query(Integer.class).single();
    }
}
