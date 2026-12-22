package com.curiosityengine.pipeline.ingest;

import com.curiosityengine.pipeline.raw.RawEntityRepository;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.staging.ParseResult;
import com.curiosityengine.pipeline.staging.RejectionSource;
import com.curiosityengine.pipeline.staging.StagedPlace;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import com.curiosityengine.pipeline.staging.WikidataPlaceParser;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Ingests one region from Wikidata into raw and staging.
 *
 * <p>Flow: record run start; discover QIDs and their revisions tile by tile; keep only items that are
 * new or whose revision is newer than the stored one; fetch those entities in batches and store
 * each in raw; then re-derive staging from the latest raw payload of <em>every</em> discovered item
 * (fetched or not): parse it and upsert it, or delete it from staging and record why it was
 * rejected; mark them seen; run the {@link NeighborIngestStep} (fetch and stage the items those
 * places link to); retire the region's places that were not seen; record success. Retirement
 * happens last, only on the success path, so a failed run retires nothing. In the result,
 * {@code fetched}, {@code rawInserted}, {@code rejected} and {@code skipped} are totals over places
 * and neighbors; {@code topicsStaged} comes from the neighbor step.
 *
 * <p><b>Failure and re-runs.</b> There is deliberately no job-wide transaction: each write commits on
 * its own, so a failure halfway keeps the work already done, and the run is marked FAILED with the
 * counts so far. Re-running is always safe: raw inserts skip identical payloads and staging upserts
 * skip unchanged rows. The network fetch is incremental (only changed revisions), but staging is
 * always re-derived from raw, so a crash between a raw insert and its staging write, or a new parser
 * rule, is repaired by the next run without refetching anything.
 */
@Component
public class IngestRegionJob {

    public static final String JOB_NAME = "ingest-region";
    private static final int DERIVE_CHUNK = 500;
    private static final Logger log = LoggerFactory.getLogger(IngestRegionJob.class);

    private final RegionCatalog regions;
    private final WikidataClient wikidata;
    private final RawEntityRepository raw;
    private final WikidataPlaceParser parser;
    private final StagedPlaceRepository staging;
    private final PipelineRunRepository runs;
    private final RawFetcher fetcher;
    private final NeighborIngestStep neighbors;

    public IngestRegionJob(RegionCatalog regions, WikidataClient wikidata, RawEntityRepository raw,
            WikidataPlaceParser parser, StagedPlaceRepository staging, PipelineRunRepository runs,
            RawFetcher fetcher, NeighborIngestStep neighbors) {
        this.regions = regions;
        this.wikidata = wikidata;
        this.raw = raw;
        this.parser = parser;
        this.staging = staging;
        this.runs = runs;
        this.fetcher = fetcher;
        this.neighbors = neighbors;
    }

    /**
     * Runs the ingest and returns what it did.
     *
     * @throws IllegalArgumentException if the region is unknown (before any run is recorded)
     * @throws RuntimeException         whatever stopped the run, after it has been recorded as FAILED
     */
    public RunCounts run(String regionCode) {
        Region region = regions.get(regionCode);
        long runId = runs.start(JOB_NAME, region.code());
        Counter counter = new Counter();
        try {
            SortedMap<String, Long> discovered = wikidata.discover(region.bounds().tiles(region.tileDegrees()));
            counter.discovered = discovered.size();
            if (discovered.isEmpty()) {
                // Bad bounds or an empty upstream answer must not read as "everything disappeared".
                throw new IllegalStateException("discovery returned no items");
            }
            log.info("Run {}: discovered {} items in {}", runId, discovered.size(), region.displayName());

            Map<String, Long> stored = raw.latestRevisions(discovered.keySet());
            List<String> toFetch = discovered.entrySet().stream()
                    .filter(e -> needsFetch(e.getValue(), stored.get(e.getKey())))
                    .map(Map.Entry::getKey)
                    .toList();
            log.info("Run {}: {} of {} items are new or changed", runId, toFetch.size(), discovered.size());

            Set<String> skipped = fetcher.fetchAndStore(toFetch, region.code(), runId, counter::add).skipped();
            deriveStaging(discovered.keySet(), skipped, region, runId, counter);
            staging.markSeen(discovered.keySet().stream().filter(q -> !skipped.contains(q)).toList(), runId);
            counter.add(neighbors.run(region.code(), runId));
            counter.retired = staging.retireUnseen(region.code(), runId);
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}", runId, counts);
            return counts;
        } catch (RuntimeException e) {
            try {
                runs.fail(runId, counter.snapshot(), e.toString());
            } catch (RuntimeException recordingFailed) {
                // Often the same outage (database down). Keep the real cause on top.
                e.addSuppressed(recordingFailed);
            }
            log.error("Run {} failed after {}", runId, counter.snapshot(), e);
            throw e;
        }
    }

    /**
     * Whether an item must be fetched. An unknown revision on either side means we cannot prove the
     * stored copy is current, so fetch. A discovered revision at or below the stored one is not a
     * change: the Query Service can lag behind the entity API, and refetching would only re-store
     * what we already hold.
     */
    public static boolean needsFetch(Long discoveredRevision, Long storedRevision) {
        return discoveredRevision == null || storedRevision == null || discoveredRevision > storedRevision;
    }

    /**
     * Makes staging match raw for every discovered item. Items this run found missing or redirected
     * are removed from staging; the rest are parsed from their latest raw payload.
     */
    private void deriveStaging(Collection<String> discovered, Set<String> skipped, Region region, long runId,
            Counter counter) {
        skipped.forEach(staging::delete);
        List<String> qids = discovered.stream().filter(q -> !skipped.contains(q)).toList();
        for (int from = 0; from < qids.size(); from += DERIVE_CHUNK) {
            List<String> chunk = qids.subList(from, Math.min(from + DERIVE_CHUNK, qids.size()));
            Map<String, String> payloads = raw.latestPayloads(chunk);
            for (String qid : chunk) {
                String payload = payloads.get(qid);
                if (payload != null) { // no raw row at all means nothing to stage: no row, no rejection
                    derive(payload, region, runId, counter);
                }
            }
            log.info("Run {}: staged {}/{}", runId, from + chunk.size(), qids.size());
        }
    }

    private void derive(String payload, Region region, long runId, Counter counter) {
        switch (parser.parse(payload)) {
            case ParseResult.Parsed parsed -> {
                StagedPlace place = parsed.place();
                if (region.bounds().contains(place.latitude(), place.longitude())) {
                    if (staging.upsert(place, region.code(), runId)) {
                        counter.stagedUpserted++;
                    }
                } else {
                    reject(place.qid(), "outside region", runId, counter);
                }
            }
            case ParseResult.Rejected rejected -> reject(rejected.qid(), rejected.reason(), runId, counter);
        }
    }

    /** A rejected item's latest revision is invalid, so it must not linger in staging from an earlier run. */
    private void reject(String qid, String reason, long runId, Counter counter) {
        staging.delete(qid);
        staging.recordRejection(runId, RejectionSource.WIKIDATA, qid, reason);
        counter.rejected++;
    }

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int fetched;
        int rawInserted;
        int stagedUpserted;
        int rejected;
        int skipped;
        int retired;
        int topicsStaged;

        void add(NeighborResult neighbor) {
            fetched += neighbor.fetched();
            rawInserted += neighbor.rawInserted();
            rejected += neighbor.rejected();
            skipped += neighbor.skipped();
            topicsStaged += neighbor.topicsStaged();
        }

        void add(FetchOutcome batch) {
            fetched += batch.fetched();
            rawInserted += batch.rawInserted();
            skipped += batch.skipped().size();
        }

        RunCounts snapshot() {
            return new RunCounts(discovered, fetched, rawInserted, stagedUpserted, rejected, skipped, retired,
                    topicsStaged, 0);
        }
    }
}
