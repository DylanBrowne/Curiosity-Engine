package com.curiosityengine.pipeline.run;

/** Lifecycle of a pipeline run. Stored by name in {@code ops.pipeline_runs.status}. */
public enum RunStatus {
    RUNNING,
    SUCCEEDED,
    FAILED
}
