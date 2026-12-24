package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.run.RunCounts;
import java.util.List;

/**
 * What one {@code enrich-music}, {@code enrich-books}, {@code enrich},
 * {@code pick-stories} or {@code enrich-osm} run did.
 *
 * @param runId   the run's id in {@code ops.pipeline_runs}
 * @param written whether staging was written (the drop guard passed)
 * @param checks  the drop-guard results, in check order
 * @param counts  the counts recorded for the run
 */
public record EnrichResult(long runId, boolean written, List<QualityCheckResult> checks, RunCounts counts) {

    public EnrichResult {
        checks = List.copyOf(checks);
    }
}
