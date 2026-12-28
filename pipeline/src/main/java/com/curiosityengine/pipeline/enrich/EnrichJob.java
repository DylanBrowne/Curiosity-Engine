package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.graph.ArticleNeeds;
import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.mediawiki.CommonsBatch;
import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import com.curiosityengine.pipeline.mediawiki.MediaWikiClient;
import com.curiosityengine.pipeline.raw.RawCommonsRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository.Text;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounter;
import com.curiosityengine.pipeline.staging.RejectionSource;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Enriches every curated place and linked topic with its English Wikipedia intro and Commons image, and
 * the places whose introduction is not enough with their full article ({@link ArticleNeeds}).
 * Global, like {@code build-graph}: logged as job {@value #JOB_NAME} with no region.
 *
 * <p>Flow: record run start; load the targets; Wikipedia: check every title's current revision,
 * fetch only the extracts that are new or changed, store them in raw; Commons: fetch the metadata
 * of every distinct file (it has no cheap revision check) and let raw drop identical payloads;
 * titles and files this run found missing are rejected without consulting raw;
 * <b>parse</b> every target's latest raw payload in memory; with those introductions, choose the places
 * that need their full article, fetch the new or changed ones, one request each, and parse them; run the
 * {@link DropGuard}; <b>write</b> staging; record success.
 *
 * <p><b>Parse before write.</b> The parse phase makes no write at all: parsed rows and would-be
 * rejections are collected as data, and only the write phase touches {@code staging.*}. A run that
 * fails while fetching or parsing therefore leaves staging exactly as the last good run left it;
 * raw keeps what it fetched, so the next run does not refetch it.
 *
 * <p><b>Drop guard.</b> Between parse and write, each source's would-be row count is checked
 * against its current staging count, and that of the articles against how many are needed; the
 * results are saved in {@code ops.quality_check_result} on every run. If a check fails, the would-be
 * rejections are recorded in {@code ops.rejected_record} for diagnosis, the run is marked FAILED
 * naming the failed checks, and staging is not touched.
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
    private static final int LOG_ARTICLES_EVERY = 100;
    private static final Logger log = LoggerFactory.getLogger(EnrichJob.class);

    private final EnrichmentTargets targets;
    private final ArticleNeeds articleNeeds;
    private final MediaWikiClient mediaWiki;
    private final RawWikipediaRepository rawWikipedia;
    private final RawCommonsRepository rawCommons;
    private final WikipediaSummaryParser summaryParser;
    private final CommonsImageParser imageParser;
    private final StagedEnrichmentRepository staging;
    private final StagedPlaceRepository rejections;
    private final PipelineRunRepository runs;
    private final QualityCheckRepository qualityChecks;

    public EnrichJob(EnrichmentTargets targets, ArticleNeeds articleNeeds, MediaWikiClient mediaWiki,
            RawWikipediaRepository rawWikipedia, RawCommonsRepository rawCommons, WikipediaSummaryParser summaryParser,
            CommonsImageParser imageParser, StagedEnrichmentRepository staging, StagedPlaceRepository rejections,
            PipelineRunRepository runs, QualityCheckRepository qualityChecks) {
        this.targets = targets;
        this.articleNeeds = articleNeeds;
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
        GuardedRun run = new GuardedRun(runId, runs, qualityChecks, log);
        RunCounter counter = new RunCounter();
        try {
            List<Target> summaryTargets = targets.wikipedia();
            List<Target> imageTargets = targets.images();
            counter.discovered = summaryTargets.size() + imageTargets.size();
            log.info("Run {}: {} Wikipedia targets, {} image targets", runId, summaryTargets.size(), imageTargets.size());

            WikipediaPages pages = fetchWikipedia(distinctKeys(summaryTargets), runId, counter);
            Set<String> missingFiles = fetchCommons(distinctKeys(imageTargets), runId, counter);

            Derived<WikipediaSummary> summaries = parseWikipedia(Text.INTRODUCTION, summaryTargets, pages.missing());
            Derived<ItemImage> images = parseImages(imageTargets, missingFiles);
            log.info("Run {}: parsed {} summaries ({} rejected), {} images ({} rejected)", runId,
                    summaries.parsed().size(), summaries.rejected().size(),
                    images.parsed().size(), images.rejected().size());

            List<Target> articleTargets = articleTargets(summaries.parsed());
            counter.discovered += articleTargets.size();
            Set<String> missingArticles =
                    fetchArticles(distinctKeys(articleTargets), pages.revisions(), runId, counter);
            Derived<WikipediaSummary> articles = parseWikipedia(Text.ARTICLE, articleTargets, missingArticles);
            log.info("Run {}: parsed {} full articles ({} rejected)", runId, articles.parsed().size(),
                    articles.rejected().size());

            List<DropCheck> drops = List.of(
                    new DropCheck(DropGuard.SUMMARY_COUNT_DROP, staging.summaryCount(), summaries.parsed().size()),
                    new DropCheck(DropGuard.IMAGE_COUNT_DROP, staging.imageCount(), images.parsed().size()),
                    new DropCheck(DropGuard.ARTICLE_COUNT_DROP, articleTargets.size(), articles.parsed().size()));
            if (!run.passesGuard(drops, acceptDrop)) {
                // Only here: a run that writes staging records them while it does. They help to explain the drop.
                recordRejections(summaries, RejectionSource.WIKIPEDIA, runId, counter);
                recordRejections(images, RejectionSource.COMMONS, runId, counter);
                recordRejections(articles, RejectionSource.WIKIPEDIA_ARTICLE, runId, counter);
                return run.blocked(counter.snapshot());
            }

            writeStaging(summaries, images, articles, runId, counter);
            return run.succeeded(counter.snapshot());
        } catch (RuntimeException e) {
            throw run.failed(e, counter.snapshot());
        }
    }

    /**
     * What one run found on Wikipedia.
     *
     * @param revisions the current revision of every title that the revision check found
     * @param missing   the titles to reject as missing: those the revision check did not find (missing or
     *                  invalid pages; they are not fetched), plus those the extracts response then left out
     *                  (deleted between check and fetch)
     */
    private record WikipediaPages(Map<String, Long> revisions, Set<String> missing) {}

    /** Checks every title's revision and stores the extracts of the new or changed ones in raw. */
    private WikipediaPages fetchWikipedia(List<String> titles, long runId, RunCounter counter) {
        Map<String, Long> upstream = new LinkedHashMap<>();
        for (List<String> batch : batches(titles, MediaWikiClient.REVISION_BATCH)) {
            upstream.putAll(mediaWiki.wikipediaRevisions(batch));
        }
        Set<String> missing = new HashSet<>(titles);
        missing.removeAll(upstream.keySet());
        counter.skipped = missing.size();

        Map<String, Long> stored = rawWikipedia.latestRevisions(Text.INTRODUCTION, upstream.keySet());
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
                if (rawWikipedia.insertIfNew(Text.INTRODUCTION, page, runId)) {
                    counter.rawInserted++;
                }
            }
            if (!unanswered.isEmpty()) {
                log.warn("Run {}: {} pages vanished between revision check and fetch: {}", runId, unanswered.size(),
                        unanswered);
                missing.addAll(unanswered);
            }
        }
        return new WikipediaPages(upstream, missing);
    }

    /** The places that need their full article, judged by the introductions this run accepted. */
    private List<Target> articleTargets(Map<String, WikipediaSummary> introductions) {
        return targets.placeArticles().stream()
                .filter(place -> introductions.containsKey(place.qid()) && articleNeeds.needsArticle(
                        place.qid(), place.types(), introductions.get(place.qid()).extract()))
                .map(place -> new Target(place.qid(), place.title()))
                .toList();
    }

    /**
     * Stores the new or changed ones of these full articles in raw, one request each.
     *
     * @param revisions the current revision of every title, from the check at the start of the run
     * @return the titles without an article in this run's response (deleted since that check)
     */
    private Set<String> fetchArticles(List<String> titles, Map<String, Long> revisions, long runId, RunCounter counter) {
        Map<String, Long> stored = rawWikipedia.latestRevisions(Text.ARTICLE, titles);
        List<String> toFetch = titles.stream()
                .filter(title -> IngestRegionJob.needsFetch(revisions.get(title), stored.get(title)))
                .toList();
        log.info("Run {}: {} of {} full articles are new or changed", runId, toFetch.size(), titles.size());
        Set<String> missing = new HashSet<>();
        for (int i = 0; i < toFetch.size(); i++) {
            String title = toFetch.get(i);
            counter.fetched++;
            Optional<FetchedPage> article = mediaWiki.wikipediaArticle(title);
            if (article.isEmpty()) {
                missing.add(title);
            } else if (rawWikipedia.insertIfNew(Text.ARTICLE, article.get(), runId)) {
                counter.rawInserted++;
            }
            if ((i + 1) % LOG_ARTICLES_EVERY == 0) {
                log.info("Run {}: fetched {} of {} full articles", runId, i + 1, toFetch.size());
            }
        }
        return missing;
    }

    /**
     * Fetches every file's metadata; raw keeps only payloads it has not seen.
     *
     * @return the file names with no usable file in this run's response (see {@link CommonsBatch#missing()})
     */
    private Set<String> fetchCommons(List<String> fileNames, long runId, RunCounter counter) {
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
     * Parses each target's latest raw introduction or article, in memory only. A title in {@code missingTitles}
     * (not found by the revision check, or left out of the response) is rejected as missing without
     * looking at raw: an older stored copy must not outlive the page.
     */
    private Derived<WikipediaSummary> parseWikipedia(Text text, List<Target> pageTargets, Set<String> missingTitles) {
        List<Target> present = pageTargets.stream().filter(t -> !missingTitles.contains(t.key())).toList();
        Map<String, String> payloads = rawWikipedia.latestPayloads(text, distinctKeys(present));
        Derived<WikipediaSummary> derived = new Derived<>(new LinkedHashMap<>(), new LinkedHashMap<>());
        for (Target target : pageTargets) {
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
     * Makes staging match the parse results: upserts the parsed rows, deletes the rejected ones and
     * records why, then deletes rows whose item is no longer a target, and articles that no place needs any more.
     */
    private void writeStaging(Derived<WikipediaSummary> summaries, Derived<ItemImage> images,
            Derived<WikipediaSummary> articles, long runId, RunCounter counter) {
        write(summaries, RejectionSource.WIKIPEDIA, staging::upsertSummary, runId, counter);
        staging.deleteSummaries(summaries.rejected().keySet());
        write(images, RejectionSource.COMMONS, staging::upsertImage, runId, counter);
        staging.deleteImages(images.rejected().keySet());
        write(articles, RejectionSource.WIKIPEDIA_ARTICLE, staging::upsertArticle, runId, counter);
        int droppedSummaries = staging.deleteSummariesNotIn(summaries.targets());
        int droppedImages = staging.deleteImagesNotIn(images.targets());
        int droppedArticles = staging.deleteArticlesNotIn(articles.parsed().keySet());
        log.info("Run {}: removed {} summaries and {} images of items that are no longer targets, and {} articles that "
                + "are rejected or no longer needed", runId, droppedSummaries, droppedImages, droppedArticles);
    }

    private <T> void write(Derived<T> derived, String source, Upsert<T> upsert, long runId, RunCounter counter) {
        derived.parsed().forEach((qid, value) -> {
            if (upsert.apply(qid, value, runId)) {
                counter.enriched++;
            }
        });
        recordRejections(derived, source, runId, counter);
    }

    private <T> void recordRejections(Derived<T> derived, String source, long runId, RunCounter counter) {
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
}
