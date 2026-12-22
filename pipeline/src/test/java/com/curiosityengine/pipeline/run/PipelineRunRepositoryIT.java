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

        runs.succeed(id, new RunCounts(12, 11, 10, 8, 2, 1, 4, 3, 7));

        PipelineRun run = runs.find(id).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(run.finishedAt()).isNotNull();
        assertThat(run.counts()).isEqualTo(new RunCounts(12, 11, 10, 8, 2, 1, 4, 3, 7));
        assertThat(run.errorMessage()).isNull();
    }

    @Test
    void failRecordsTruncatedError() {
        long id = runs.start("ingest-region", "puget-sound");

        runs.fail(id, new RunCounts(50, 50, 3, 0, 0, 0, 0, 0, 0), "x".repeat(5000));

        PipelineRun run = runs.find(id).orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.finishedAt()).isNotNull();
        assertThat(run.counts()).isEqualTo(new RunCounts(50, 50, 3, 0, 0, 0, 0, 0, 0));
        assertThat(run.errorMessage()).hasSize(2000);
    }

    @Test
    void findReturnsEmptyForUnknownRun() {
        assertThat(runs.find(-1)).isEmpty();
    }

    @Test
    void globalRunHasNullRegionAndCounts() {
        long ok = runs.start("global-it");
        runs.succeed(ok);
        long bad = runs.start("global-it");
        runs.fail(bad, "x".repeat(5000));

        PipelineRun succeeded = runs.find(ok).orElseThrow();
        assertThat(succeeded.regionCode()).isNull();
        assertThat(succeeded.counts()).isNull();
        assertThat(succeeded.status()).isEqualTo(RunStatus.SUCCEEDED);
        PipelineRun failed = runs.find(bad).orElseThrow();
        assertThat(failed.regionCode()).isNull();
        assertThat(failed.counts()).isNull();
        assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
        assertThat(failed.errorMessage()).hasSize(2000);
    }

    @Test
    void latestSucceededIdSkipsFailedAndRunning() {
        assertThat(runs.latestSucceededId("latest-it-none")).isEmpty();
        long first = runs.start("latest-it");
        runs.succeed(first);
        long second = runs.start("latest-it");
        runs.succeed(second);
        long failed = runs.start("latest-it");
        runs.fail(failed, "boom");
        runs.start("latest-it"); // still RUNNING

        assertThat(runs.latestSucceededId("latest-it")).hasValue(second);
    }
}
