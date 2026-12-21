package com.curiosityengine.pipeline.ingest;

/**
 * What the neighbor step did in one run.
 *
 * @param fetched      neighbor QIDs sent to the entity API
 * @param rawInserted  new raw rows stored for neighbors
 * @param topicsStaged topic rows inserted or actually changed
 * @param rejected     neighbors that failed parsing rules (see {@code ops.rejected_record})
 * @param skipped      neighbor QIDs the source reported as missing or redirected
 */
public record NeighborResult(int fetched, int rawInserted, int topicsStaged, int rejected, int skipped) {

    public static final NeighborResult ZERO = new NeighborResult(0, 0, 0, 0, 0);
}
