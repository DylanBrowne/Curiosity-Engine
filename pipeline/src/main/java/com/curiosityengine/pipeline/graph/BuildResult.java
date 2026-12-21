package com.curiosityengine.pipeline.graph;

import java.util.List;

/**
 * Outcome of a {@code build-graph} run that completed its checks.
 *
 * @param runId    the run in {@code ops.pipeline_runs}
 * @param promoted true if the new graph was committed; false if a blocking check failed and the
 *                 previous graph was kept
 * @param checks   every check result, passed or not
 */
public record BuildResult(long runId, boolean promoted, List<QualityCheckResult> checks) {}
