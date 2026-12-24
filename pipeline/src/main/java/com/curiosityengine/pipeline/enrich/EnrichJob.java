package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.mediawiki.CommonsBatch;
import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import com.curiosityengine.pipeline.mediawiki.MediaWikiClient;
import com.curiosityengine.pipeline.raw.RawCommonsRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.staging.RejectionSource;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Enriches every curated place and linked topic with its English Wikipedia intro and Commons image.
 * Global, like {@code build-graph}: logged as job {@value #JOB_NAME} with no region.
 *
 * <p>Flow: record run start; load the targets; Wikipedia: check every title's current revision,
 * fetch only the extracts that are new or changed, store them in raw; Commons: fetch the metadata
 * of every distinct file (it has no cheap revision check) and let raw drop identical payloads;
 * titles and files this run found missing are rejected without consulting raw;
 * <b>parse</b> every target's latest raw payload in memory; run the {@link DropGuard}; <b>write</b>
 * staging; record success.
 *
 * <p><b>Parse before write.</b> The parse phase makes no write at all: parsed rows and would-be
 * rejections are collected as data, and only the write phase touches {@code staging.*}. A run that
 * fails while fetching or parsing therefore leaves staging exactly as the last good run left it;
 * raw keeps what it fetched, so the next run does not refetch it.
 *
 * <p><b>Drop guard.</b> Between parse and write, each source's would-be row count is checked
 * against its current staging count; the results are saved in {@code ops.quality_check_result} on
 * every run. If a check fails, the would-be rejections are recorded in {@code ops.rejected_record}
 * for diagnosis, the run is marked FAILED naming the failed checks, and staging is not touched.
 * Only {@code run(true)} ({@code --accept-drop}) gets past a failing check.
 *
 * <p><b>Failure and re-runs.</b> As in {@link IngestRegionJob}, there is no job-wide transaction.
 * A failure marks the run FAILED with the counts so far. Staging is always re-derived from raw, so
 * a crash inside the write phase is repaired by the next run.
 */
@Component
public class EnrichJob {

    public static final String JOB_NAME = "enrich";
    private static final String PAGE_MISSING = "wikipedia: page missing";
    private static final String FILE_MISSING = "commons: file missing";
    private static final Logger log = LoggerFactory.getLogger(EnrichJob.class);

    private final EnrichmentTargets targets;
    private final MediaWikiClient mediaWiki;
    private final RawWikipediaRepository rawWikipedia;
    private final RawCommonsRepository rawCommons;
    private final WikipediaSummaryParser summaryParser;
    private final CommonsImageParser imageParser;
    private final StagedEnrichmentRepository staging;
    private final StagedPlaceRepository rejections;
    private final PipelineRunRepository runs;
    private final QualityCheckRepository qualityChecks;

    public EnrichJob(EnrichmentTargets targets, MediaWikiClient mediaWiki, RawWikipediaRepository rawWikipedia,
            RawCommonsRepository rawCommons, WikipediaSummaryParser summaryParser, CommonsImageParser imageParser,
            StagedEnrichmentRepository staging, StagedPlaceRepository rejections, PipelineRunRepository runs,
            QualityCheckRepository qualityChecks) {
        this.targets = targets;
        this.mediaWiki = mediaWiki;
        this.rawWikipedia = rawWikipedia;
        this.rawCommons = rawCommons;
        this.summaryParser = summaryParser;
        this.imageParser = imageParser;
        this.staging = staging;
        this.rejections = rejections;
        this.runs = runs;
        this.qualityChecks = qualityChecks;
    }

    /**
     * Runs the enrichment and returns what it did.
     *
     * @param acceptDrop let the run write staging even if a drop-guard check fails ({@code --accept-drop})
     * @return the result; {@code written} is false when the drop guard stopped the run, which is then FAILED
     * @throws RuntimeException whatever stopped the run, after it has been recorded as FAILED
     */
    public EnrichResult run(boolean acceptDrop) {
        long runId = runs.start(JOB_NAME);
        Counter counter = new Counter();
        String guardMessage = null; // set once the drop guard has stopped the run
        try {
            List<Target> summaryTargets = targets.wikipedia();
            List<Target> imageTargets = targets.images();
            counter.discovered = summaryTargets.size() + imageTargets.size();
            log.info("Run {}: {} Wikipedia targets, {} image targets", runId, summaryTargets.size(), imageTargets.size());

            Set<String> missingTitles = fetchWikipedia(distinctKeys(summaryTargets), runId, counter);
            Set<String> missingFiles = fetchCommons(distinctKeys(imageTargets), runId, counter);

            Derived<WikipediaSummary> summaries = parseSummaries(summaryTargets, missingTitles);
            Derived<ItemImage> images = parseImages(imageTargets, missingFiles);
            log.info("Run {}: parsed {} summaries ({} rejected), {} images ({} rejected)", runId,
                    summaries.parsed().size(), summaries.rejected().size(),
                    images.parsed().size(), images.rejected().size());

            List<DropCheck> drops = List.of(
                    new DropCheck(DropGuard.SUMMARY_COUNT_DROP, staging.summaryCount(), summaries.parsed().size()),
                    new DropCheck(DropGuard.IMAGE_COUNT_DROP, staging.imageCount(), images.parsed().size()));
            List<QualityCheckResult> checks = drops.stream().map(d -> DropGuard.check(d, acceptDrop)).toList();
            Set<String> failedNames = checks.stream().filter(c -> !c.passed()).map(QualityCheckResult::name)
                    .collect(Collectors.toSet());
            List<DropCheck> failed = drops.stream().filter(d -> failedNames.contains(d.name())).toList();
            if (!failed.isEmpty()) {
                guardMessage = DropGuard.failureMessage(failed);
            }
            qualityChecks.saveAll(runId, checks);
            if (guardMessage != null) {
                return stopByGuard(runId, guardMessage, checks, summaries, images, counter);
            }

            writeStaging(summaries, images, runId, counter);
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}", runId, counts);
            return new EnrichResult(runId, true, checks, counts);
        } catch (RuntimeException e) {
            try {
                // If the guard stopped the run, its verdict stays first: recording it is what failed.
                String message = guardMessage == null ? e.toString() : guardMessage + "; then " + e;
                runs.fail(runId, counter.snapshot(), message);
            } catch (RuntimeException recordingFailed) {
                // Often the same outage (database down). Keep the real cause on top.
                e.addSuppressed(recordingFailed);
            }
            log.error("Run {} failed after {}", runId, counter.snapshot(), e);
            throw e;
        }
    }

    /**
     * Checks every title's revision and stores the extracts of the new or changed ones in raw.
     *
     * @return the titles to reject as missing: those the revision check did not find (missing or
     *     invalid pages; they are not fetched), plus those the extracts response then left out (deleted
     *     between check and fetch)
     */
    private Set<String> fetchWikipedia(List<String> titles, long runId, Counter counter) {
        Map<String, Long> upstream = new LinkedHashMap<>();
        for (List<String> batch : batches(titles, MediaWikiClient.REVISION_BATCH)) {
            upstream.putAll(mediaWiki.wikipediaRevisions(batch));
        }
        Set<String> missing = new HashSet<>(titles);
        missing.removeAll(upstream.keySet());
        counter.skipped = missing.size();

        Map<String, Long> stored = rawWikipedia.latestRevisions(upstream.keySet());
        List<String> toFetch = upstream.entrySet().stream()
                .filter(e -> IngestRegionJob.needsFetch(e.getValue(), stored.get(e.getKey())))
                .map(Map.Entry::getKey)
                .toList();
        log.info("Run {}: {} of {} Wikipedia pages are new or changed, {} missing", runId, toFetch.size(),
                titles.size(), missing.size());
        for (List<String> batch : batches(toFetch, MediaWikiClient.EXTRACT_BATCH)) {
            counter.fetched += batch.size();
            Set<String> unanswered = new HashSet<>(batch);
            for (FetchedPage page : mediaWiki.wikipediaExtracts(batch)) {
                unanswered.remove(page.requestedTitle());
                if (rawWikipedia.insertIfNew(page, runId)) {
                    counter.rawInserted++;
                }
            }
            if (!unanswered.isEmpty()) {
                log.warn("Run {}: {} pages vanished between revision check and fetch: {}", runId, unanswered.size(),
                        unanswered);
                missing.addAll(unanswered);
            }
        }
        return missing;
    }

    /**
     * Fetches every file's metadata; raw keeps only payloads it has not seen.
     *
     * @return the file names with no usable file in this run's response (see {@link CommonsBatch#missing()})
     */
    private Set<String> fetchCommons(List<String> fileNames, long runId, Counter counter) {
        Set<String> missing = new HashSet<>();
        for (List<String> batch : batches(fileNames, MediaWikiClient.FILE_BATCH)) {
            counter.fetched += batch.size();
            CommonsBatch fetched = mediaWiki.commonsFiles(batch);
            for (FetchedPage page : fetched.pages()) {
                if (rawCommons.insertIfNew(page, runId)) {
                    counter.rawInserted++;
                }
            }
            missing.addAll(fetched.missing());
        }
        log.info("Run {}: fetched metadata of {} Commons files, {} missing", runId, fileNames.size(), missing.size());
        return missing;
    }

    /**
     * Parses each target's latest raw page, in memory only. A title in {@code missingTitles} (not found
     * by the revision check, or left out of the extracts response) is rejected as missing without
     * looking at raw: an older stored copy must not outlive the page.
     */
    private Derived<WikipediaSummary> parseSummaries(List<Target> summaryTargets, Set<String> missingTitles) {
        List<Target> present = summaryTargets.stream().filter(t -> !missingTitles.contains(t.key())).toList();
        Map<String, String> payloads = rawWikipedia.latestPayloads(distinctKeys(present));
        Derived<WikipediaSummary> derived = new Derived<>(new LinkedHashMap<>(), new LinkedHashMap<>());
        for (Target target : summaryTargets) {
            String payload = missingTitles.contains(target.key()) ? null : payloads.get(target.key());
            derived.add(target.qid(), payload == null
                    ? new EnrichParse.Rejected<>(PAGE_MISSING)
                    : summaryParser.parse(payload, target.qid()));
        }
        return derived;
    }

    /**
     * Parses each target's latest raw file metadata, in memory only. Several targets may share a file.
     * A file this run found missing is rejected without looking at raw, as for Wikipedia: its missing
     * page has no {@code lastrevid}, so raw ordering would otherwise prefer the older present copy.
     */
    private Derived<ItemImage> parseImages(List<Target> imageTargets, Set<String> missingFiles) {
        List<Target> present = imageTargets.stream().filter(t -> !missingFiles.contains(t.key())).toList();
        Map<String, String> payloads = rawCommons.latestPayloads(distinctKeys(present));
        Derived<ItemImage> derived = new Derived<>(new LinkedHashMap<>(), new LinkedHashMap<>());
        for (Target target : imageTargets) {
            String payload = missingFiles.contains(target.key()) ? null : payloads.get(target.key());
            derived.add(target.qid(), payload == null
                    ? new EnrichParse.Rejected<>(FILE_MISSING)
                    : imageParser.parse(target.key(), payload));
        }
        return derived;
    }

    /**
     * Ends a run the drop guard stopped: records the would-be rejections (an {@code ops} write, so the
     * cause of the drop can be diagnosed) and marks the run FAILED with the counts so far. Nothing is
     * upserted, so {@code enriched} is 0; staging is not touched. If recording throws, the caller's
     * catch marks the run FAILED with {@code message} first.
     */
    private EnrichResult stopByGuard(long runId, String message, List<QualityCheckResult> checks,
            Derived<WikipediaSummary> summaries, Derived<ItemImage> images, Counter counter) {
        recordRejections(summaries, RejectionSource.WIKIPEDIA, runId, counter);
        recordRejections(images, RejectionSource.COMMONS, runId, counter);
        RunCounts counts = counter.snapshot();
        runs.fail(runId, counts, message);
        log.error("Run {} stopped by the drop guard, staging left unchanged: {}", runId, message);
        return new EnrichResult(runId, false, checks, counts);
    }

    /**
     * Makes staging match the parse results: upserts the parsed rows, deletes the rejected ones and
     * records why, then deletes rows whose item is no longer a target.
     */
    private void writeStaging(Derived<WikipediaSummary> summaries, Derived<ItemImage> images, long runId,
            Counter counter) {
        write(summaries, RejectionSource.WIKIPEDIA, staging::upsertSummary, runId, counter);
        staging.deleteSummaries(summaries.rejected().keySet());
        write(images, RejectionSource.COMMONS, staging::upsertImage, runId, counter);
        staging.deleteImages(images.rejected().keySet());
        int droppedSummaries = staging.deleteSummariesNotIn(summaries.targets());
        int droppedImages = staging.deleteImagesNotIn(images.targets());
        log.info("Run {}: removed {} summaries and {} images of items that are no longer targets", runId,
                droppedSummaries, droppedImages);
    }

    private <T> void write(Derived<T> derived, String source, Upsert<T> upsert, long runId, Counter counter) {
        derived.parsed().forEach((qid, value) -> {
            if (upsert.apply(qid, value, runId)) {
                counter.enriched++;
            }
        });
        recordRejections(derived, source, runId, counter);
    }

    private <T> void recordRejections(Derived<T> derived, String source, long runId, Counter counter) {
        derived.rejected().forEach((qid, reason) -> {
            rejections.recordRejection(runId, source, qid, reason);
            counter.rejected++;
        });
    }

    private static List<String> distinctKeys(List<Target> targets) {
        return targets.stream().map(Target::key).distinct().toList();
    }

    private static List<List<String>> batches(List<String> items, int size) {
        List<List<String>> batches = new ArrayList<>();
        for (int from = 0; from < items.size(); from += size) {
            batches.add(items.subList(from, Math.min(from + size, items.size())));
        }
        return batches;
    }

    @FunctionalInterface
    private interface Upsert<T> {
        boolean apply(String qid, T value, long runId);
    }

    /**
     * One source's parse results, keyed by QID: the rows to stage and the would-be rejections.
     * Every target lands in exactly one of the two maps.
     */
    private record Derived<T>(Map<String, T> parsed, Map<String, String> rejected) {

        void add(String qid, EnrichParse<T> result) {
            switch (result) {
                case EnrichParse.Parsed<T> p -> parsed.put(qid, p.value());
                case EnrichParse.Rejected<T> r -> rejected.put(qid, r.reason());
            }
        }

        /** Every target QID of this source. */
        Set<String> targets() {
            Set<String> all = new HashSet<>(parsed.keySet());
            all.addAll(rejected.keySet());
            return all;
        }
    }

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int fetched;
        int rawInserted;
        int enriched;
        int rejected;
        int skipped;

        RunCounts snapshot() {
            return new RunCounts(discovered, fetched, rawInserted, 0, rejected, skipped, 0, 0, enriched);
        }
    }
}
