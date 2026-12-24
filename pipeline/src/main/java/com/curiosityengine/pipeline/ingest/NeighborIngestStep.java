package com.curiosityengine.pipeline.ingest;

import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import org.springframework.stereotype.Component;

/**
 * The one-hop part of an ingest run: stages the items that this run's places link to (architects,
 * styles, ...) as topics.
 */
@Component
public class NeighborIngestStep {

    private final StagedPlaceRepository places;
    private final TopicStager topics;

    public NeighborIngestStep(StagedPlaceRepository places, TopicStager topics) {
        this.places = places;
        this.topics = topics;
    }

    /**
     * Fetches and stages the link targets of the region's places seen in this run. With no targets
     * it makes no request at all.
     */
    public NeighborResult run(String regionCode, long runId) {
        return topics.stage(places.neighborTargets(regionCode, runId), runId);
    }
}
