package com.curiosityengine.pipeline.run;

import java.time.Instant;

/**
 * A row of {@code ops.pipeline_runs}. {@code regionCode} is null for runs that span regions;
 * {@code finishedAt}, {@code counts}, {@code errorMessage} may be null.
 */
public record PipelineRun(
        long id,
        String jobName,
        String regionCode,
        RunStatus status,
        Instant startedAt,
        Instant finishedAt,
        RunCounts counts,
        String errorMessage) {}
