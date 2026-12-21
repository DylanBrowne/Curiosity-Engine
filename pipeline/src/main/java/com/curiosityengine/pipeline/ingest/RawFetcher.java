package com.curiosityengine.pipeline.ingest;

import com.curiosityengine.pipeline.raw.RawEntityRepository;
import com.curiosityengine.pipeline.wikidata.FetchResult;
import com.curiosityengine.pipeline.wikidata.FetchedEntity;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Fetches entities from Wikidata in batches and stores each in raw. Shared by the place and neighbor steps. */
@Component
public class RawFetcher {

    private static final Logger log = LoggerFactory.getLogger(RawFetcher.class);

    private final WikidataClient wikidata;
    private final RawEntityRepository raw;

    public RawFetcher(WikidataClient wikidata, RawEntityRepository raw) {
        this.wikidata = wikidata;
        this.raw = raw;
    }

    /** Same as {@link #fetchAndStore(List, String, long, Consumer)}, without per-batch progress. */
    public FetchOutcome fetchAndStore(List<String> qids, String regionCode, long runId) {
        return fetchAndStore(qids, regionCode, runId, batch -> {});
    }

    /**
     * Fetches the QIDs in batches of {@value WikidataClient#MAX_BATCH} and stores them in raw.
     *
     * @param regionCode the region recorded on the raw rows, or null for items fetched for another reason
     *                   (neighbors)
     * @param onBatch    called with each batch's own outcome as soon as it is stored, so a caller can keep
     *                   an accurate tally even if a later batch throws
     * @return the totals over all batches
     */
    public FetchOutcome fetchAndStore(List<String> qids, String regionCode, long runId,
            Consumer<FetchOutcome> onBatch) {
        Set<String> skipped = new HashSet<>();
        int fetched = 0;
        int rawInserted = 0;
        for (int from = 0; from < qids.size(); from += WikidataClient.MAX_BATCH) {
            List<String> batch = qids.subList(from, Math.min(from + WikidataClient.MAX_BATCH, qids.size()));
            FetchResult result = wikidata.fetchBatch(batch);
            int inserted = 0;
            for (FetchedEntity entity : result.entities()) {
                if (raw.insertIfNew(entity, regionCode, runId)) {
                    inserted++;
                }
            }
            fetched += batch.size();
            rawInserted += inserted;
            skipped.addAll(result.skippedQids());
            onBatch.accept(new FetchOutcome(batch.size(), inserted, Set.copyOf(result.skippedQids())));
            log.info("Run {}: fetched {}/{}", runId, from + batch.size(), qids.size());
        }
        return new FetchOutcome(fetched, rawInserted, skipped);
    }
}
