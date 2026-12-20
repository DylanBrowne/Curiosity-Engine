package com.curiosityengine.pipeline.wikidata;

import java.util.List;

/**
 * Outcome of one entity batch.
 *
 * @param skippedQids requested QIDs that are deleted ("missing"), redirected to another item, or
 *                    absent from the response. Redirect targets are discovered on their own, so
 *                    skipping the old ID avoids storing the same item twice.
 */
public record FetchResult(List<FetchedEntity> entities, List<String> skippedQids) {

    public FetchResult {
        entities = List.copyOf(entities);
        skippedQids = List.copyOf(skippedQids);
    }
}
