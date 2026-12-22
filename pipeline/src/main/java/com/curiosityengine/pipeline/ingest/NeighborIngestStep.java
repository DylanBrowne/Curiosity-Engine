package com.curiosityengine.pipeline.ingest;

import com.curiosityengine.pipeline.raw.RawEntityRepository;
import com.curiosityengine.pipeline.staging.RejectionSource;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import com.curiosityengine.pipeline.staging.StagedTopic;
import com.curiosityengine.pipeline.staging.StagedTopicRepository;
import com.curiosityengine.pipeline.staging.TopicParseResult;
import com.curiosityengine.pipeline.staging.WikidataTopicParser;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The one-hop part of an ingest run: fetches the items that this run's places link to (architects,
 * styles, ...) and stages them as topics.
 *
 * <p>Same incremental rule as places: ask the Query Service for the targets' current revisions
 * (cheap, 200 per request), fetch only those that are new or changed, and store them in raw with no
 * region. Then <em>every</em> target's topic row is re-derived from its latest raw payload, so a
 * crash or a parser change heals without refetching. Topics are never retired: the curated graph
 * includes a topic only while a current place links to it.
 */
@Component
public class NeighborIngestStep {

    private static final int DERIVE_CHUNK = 500;
    private static final Logger log = LoggerFactory.getLogger(NeighborIngestStep.class);

    private final StagedPlaceRepository places;
    private final WikidataClient wikidata;
    private final RawEntityRepository raw;
    private final RawFetcher fetcher;
    private final WikidataTopicParser parser;
    private final StagedTopicRepository topics;

    public NeighborIngestStep(StagedPlaceRepository places, WikidataClient wikidata, RawEntityRepository raw,
            RawFetcher fetcher, WikidataTopicParser parser, StagedTopicRepository topics) {
        this.places = places;
        this.wikidata = wikidata;
        this.raw = raw;
        this.fetcher = fetcher;
        this.parser = parser;
        this.topics = topics;
    }

    /**
     * Fetches and stages the link targets of the region's places seen in this run. With no targets
     * it makes no request at all.
     */
    public NeighborResult run(String regionCode, long runId) {
        SortedSet<String> targets = places.neighborTargets(regionCode, runId);
        if (targets.isEmpty()) {
            return NeighborResult.ZERO;
        }
        Map<String, Long> discovered = wikidata.fetchRevisions(targets);
        Map<String, Long> stored = raw.latestRevisions(targets);
        List<String> toFetch = targets.stream()
                .filter(q -> IngestRegionJob.needsFetch(discovered.get(q), stored.get(q)))
                .toList();
        log.info("Run {}: {} neighbors, {} new or changed", runId, targets.size(), toFetch.size());

        FetchOutcome fetch = fetcher.fetchAndStore(toFetch, null, runId);
        int topicsStaged = 0;
        int rejected = 0;
        fetch.skipped().forEach(topics::delete);
        List<String> qids = targets.stream().filter(q -> !fetch.skipped().contains(q)).toList();
        for (int from = 0; from < qids.size(); from += DERIVE_CHUNK) {
            List<String> chunk = qids.subList(from, Math.min(from + DERIVE_CHUNK, qids.size()));
            Map<String, String> payloads = raw.latestPayloads(chunk);
            for (String qid : chunk) {
                String payload = payloads.get(qid);
                if (payload == null) { // no raw row at all means nothing to stage: no row, no rejection
                    continue;
                }
                switch (parser.parse(payload)) {
                    case TopicParseResult.Parsed parsed -> {
                        StagedTopic topic = parsed.topic();
                        if (topics.upsert(topic, runId)) {
                            topicsStaged++;
                        }
                    }
                    case TopicParseResult.Rejected rejection -> {
                        // The latest revision is invalid, so the topic must not linger from an earlier run.
                        topics.delete(rejection.qid());
                        places.recordRejection(runId, RejectionSource.WIKIDATA, rejection.qid(), rejection.reason());
                        rejected++;
                    }
                }
            }
        }
        return new NeighborResult(fetch.fetched(), fetch.rawInserted(), topicsStaged, rejected,
                fetch.skipped().size());
    }
}
