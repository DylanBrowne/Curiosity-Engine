package com.curiosityengine.pipeline.ingest;

import java.util.Set;

/**
 * What {@link RawFetcher#fetchAndStore} did.
 *
 * @param fetched     QIDs sent to the entity API
 * @param rawInserted new raw rows stored
 * @param skipped     QIDs the source reported as missing or redirected
 */
public record FetchOutcome(int fetched, int rawInserted, Set<String> skipped) {

    public FetchOutcome {
        skipped = Set.copyOf(skipped);
    }
}
