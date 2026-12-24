package com.curiosityengine.pipeline.ingest;

/**
 * What {@link TopicStager} did with the items it was given.
 *
 * @param fetched      QIDs sent to the entity API
 * @param rawInserted  new raw rows stored
 * @param topicsStaged topic rows inserted or actually changed
 * @param rejected     items that failed parsing rules (see {@code ops.rejected_record})
 * @param skipped      QIDs the source reported as missing or redirected
 */
public record NeighborResult(int fetched, int rawInserted, int topicsStaged, int rejected, int skipped) {

    public static final NeighborResult ZERO = new NeighborResult(0, 0, 0, 0, 0);
}
