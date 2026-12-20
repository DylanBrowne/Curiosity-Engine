package com.curiosityengine.pipeline.ingest;

import com.curiosityengine.pipeline.raw.RawEntityRepository;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.staging.ParseResult;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import com.curiosityengine.pipeline.staging.WikidataPlaceParser;
import com.curiosityengine.pipeline.wikidata.FetchResult;
import com.curiosityengine.pipeline.wikidata.FetchedEntity;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Ingests one region from Wikidata into raw and staging.
 *
 * <p>Flow: record run start; discover QIDs tile by tile; then, batch by batch, fetch entities, store
 * each in raw, parse it, and upsert it into staging (or record why it was rejected); record success.
 *
 * <p><b>Failure and re-runs.</b> There is deliberately no job-wide transaction: each write commits on
 * its own, so a failure halfway keeps the work already done, and the run is marked FAILED with the
 * counts so far. Re-running is always safe: raw inserts skip identical payloads and staging upserts
 * skip unchanged rows, so a re-run only does the work that is still missing.
 */
@Component
public class IngestRegionJob {

    static final String JOB_NAME = "ingest-region";
    private static final Logger log = LoggerFactory.getLogger(IngestRegionJob.class);

    private final RegionCatalog regions;
    private final WikidataClient wikidata;
    private final RawEntityRepository raw;
    private final WikidataPlaceParser parser;
    private final StagedPlaceRepository staging;
    private final PipelineRunRepository runs;

    public IngestRegionJob(RegionCatalog regions, WikidataClient wikidata, RawEntityRepository raw,
            WikidataPlaceParser parser, StagedPlaceRepository staging, PipelineRunRepository runs) {
        this.regions = regions;
        this.wikidata = wikidata;
        this.raw = raw;
        this.parser = parser;
        this.staging = staging;
        this.runs = runs;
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
            List<String> qids = new ArrayList<>(wikidata.discoverQids(region.bounds().tiles(region.tileDegrees())));
            counter.discovered = qids.size();
            log.info("Run {}: discovered {} items in {}", runId, qids.size(), region.displayName());

            for (int from = 0; from < qids.size(); from += WikidataClient.MAX_BATCH) {
                List<String> batch = qids.subList(from, Math.min(from + WikidataClient.MAX_BATCH, qids.size()));
                FetchResult result = wikidata.fetchBatch(batch);
                counter.skipped += result.skippedQids().size();
                for (FetchedEntity entity : result.entities()) {
                    process(entity, region.code(), runId, counter);
                }
                log.info("Run {}: processed {}/{}", runId, from + batch.size(), qids.size());
            }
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

    private void process(FetchedEntity entity, String regionCode, long runId, Counter counter) {
        if (raw.insertIfNew(entity, regionCode, runId)) {
            counter.rawInserted++;
        }
        switch (parser.parse(entity.json())) {
            case ParseResult.Parsed parsed -> {
                if (staging.upsert(parsed.place(), regionCode, runId)) {
                    counter.stagedUpserted++;
                }
            }
            case ParseResult.Rejected rejected -> {
                staging.recordRejection(runId, rejected.qid(), rejected.reason());
                counter.rejected++;
            }
        }
    }

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int rawInserted;
        int stagedUpserted;
        int rejected;
        int skipped;

        RunCounts snapshot() {
            return new RunCounts(discovered, rawInserted, stagedUpserted, rejected, skipped);
        }
    }
}
