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
 * Fetches items that belong in the graph beside our places, and stages them as topics: what places link to
 * (architects, styles, ...) and the artists of their music moments.
 *
 * <p>Same incremental rule as places: ask the Query Service for the items' current revisions
 * (cheap, 200 per request), fetch only those that are new or changed, and store them in raw with no
 * region. Then <em>every</em> item's topic row is re-derived from its latest raw payload, so a
 * crash or a parser change heals without refetching. Topics are never retired: the curated graph
 * includes a topic only while a current place links to it.
 */
@Component
public class TopicStager {

    private static final int DERIVE_CHUNK = 500;
    private static final Logger log = LoggerFactory.getLogger(TopicStager.class);

    private final StagedPlaceRepository places;
    private final WikidataClient wikidata;
    private final RawEntityRepository raw;
    private final RawFetcher fetcher;
    private final WikidataTopicParser parser;
    private final StagedTopicRepository topics;

    public TopicStager(StagedPlaceRepository places, WikidataClient wikidata, RawEntityRepository raw,
            RawFetcher fetcher, WikidataTopicParser parser, StagedTopicRepository topics) {
        this.places = places;
        this.wikidata = wikidata;
        this.raw = raw;
        this.fetcher = fetcher;
        this.parser = parser;
        this.topics = topics;
    }

    /** Fetches and stages the given items. With none it makes no request at all. */
    public NeighborResult stage(SortedSet<String> qids, long runId) {
        if (qids.isEmpty()) {
            return NeighborResult.ZERO;
        }
        Map<String, Long> discovered = wikidata.fetchRevisions(qids);
        Map<String, Long> stored = raw.latestRevisions(qids);
        List<String> toFetch = qids.stream()
                .filter(q -> IngestRegionJob.needsFetch(discovered.get(q), stored.get(q)))
                .toList();
        log.info("Run {}: {} topics, {} new or changed", runId, qids.size(), toFetch.size());

        FetchOutcome fetch = fetcher.fetchAndStore(toFetch, null, runId);
        int topicsStaged = 0;
        int rejected = 0;
        fetch.skipped().forEach(topics::delete);
        List<String> present = qids.stream().filter(q -> !fetch.skipped().contains(q)).toList();
        for (int from = 0; from < present.size(); from += DERIVE_CHUNK) {
            List<String> chunk = present.subList(from, Math.min(from + DERIVE_CHUNK, present.size()));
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
