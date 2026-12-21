package com.curiosityengine.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PipelineRunRepositoryIT extends PostgresTestBase {

    @Autowired
    PipelineRunRepository runs;

    @Test
    void startCreatesRunningRun() {
        long id = runs.start("ingest-region", "puget-sound");

        PipelineRun run = runs.find(id).orElseThrow();
        assertThat(run.jobName()).isEqualTo("ingest-region");
        assertThat(run.regionCode()).isEqualTo("puget-sound");
        assertThat(run.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(run.startedAt()).isNotNull();
        assertThat(run.finishedAt()).isNull();
    }

    @Test
    void succeedRecordsCountsAndFinishTime() {
        long id = runs.start("ingest-region", "puget-sound");

        runs.succeed(id, new RunCounts(12, 11, 10, 8, 2, 1, 4, 3));

        PipelineRun run = runs.find(id).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(run.finishedAt()).isNotNull();
        assertThat(run.counts()).isEqualTo(new RunCounts(12, 11, 10, 8, 2, 1, 4, 3));
        assertThat(run.errorMessage()).isNull();
    }

    @Test
    void failRecordsTruncatedError() {
        long id = runs.start("ingest-region", "puget-sound");

        runs.fail(id, new RunCounts(50, 50, 3, 0, 0, 0, 0, 0), "x".repeat(5000));

        PipelineRun run = runs.find(id).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.finishedAt()).isNotNull();
        assertThat(run.counts()).isEqualTo(new RunCounts(50, 50, 3, 0, 0, 0, 0, 0));
        assertThat(run.errorMessage()).hasSize(2000);
    }

    @Test
    void findReturnsEmptyForUnknownRun() {
        assertThat(runs.find(-1)).isEmpty();
    }
}
