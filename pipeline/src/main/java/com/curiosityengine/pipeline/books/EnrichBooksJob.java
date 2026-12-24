package com.curiosityengine.pipeline.books;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.raw.RawJsonStore;
import com.curiosityengine.pipeline.raw.RawJsonStore.Table;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stages the books about one region's towns, and those written by the people its places link to.
 *
 * <p>Flow: record run start; load the towns and people; ask Open Library for the works of each, store the replies in
 * raw and choose the few to show; run the {@link DropGuard}; <b>write</b> staging in one transaction; record success.
 *
 * <p><b>Failure and re-runs.</b> A request that still fails after the retries ends the run. So does finding no book
 * for anyone, even with {@code --accept-drop}. A run that fails, or that the guard stops, leaves staging exactly as
 * it was; only {@code run(region, true)} ({@code --accept-drop}) gets past the guard. Raw rows stay, because they are
 * history. Running the job again is always safe.
 */
@Component
public class EnrichBooksJob {

    public static final String JOB_NAME = "enrich-books";
    private static final Logger log = LoggerFactory.getLogger(EnrichBooksJob.class);

    private final RegionCatalog regions;
    private final StagedBookRepository staging;
    private final OpenLibraryClient openLibrary;
    private final RawJsonStore raw;
    private final BookParser parser;
    private final BookSelector selector;
    private final QualityCheckRepository qualityChecks;
    private final PipelineRunRepository runs;

    EnrichBooksJob(RegionCatalog regions, StagedBookRepository staging, OpenLibraryClient openLibrary,
            RawJsonStore raw, BookParser parser, BookSelector selector, QualityCheckRepository qualityChecks,
            PipelineRunRepository runs) {
        this.regions = regions;
        this.staging = staging;
        this.openLibrary = openLibrary;
        this.raw = raw;
        this.parser = parser;
        this.selector = selector;
        this.qualityChecks = qualityChecks;
        this.runs = runs;
    }

    /**
     * Runs the job for one region and returns what it did.
     *
     * @param acceptDrop let the run write staging even if the drop guard's check fails ({@code --accept-drop})
     * @return the result; {@code written} is false when the drop guard stopped the run, which is then FAILED
     * @throws IllegalArgumentException if the region is unknown or has no Open Library place suffix (before any run
     *                                  is recorded)
     * @throws RuntimeException         whatever stopped the run, after it has been recorded as FAILED
     */
    public EnrichResult run(String regionCode, boolean acceptDrop) {
        Region region = regions.get(regionCode);
        String placeSuffix = region.requiredOpenLibraryPlaceSuffix();
        long runId = runs.start(JOB_NAME, region.code());
        Counter counter = new Counter();
        String guardMessage = null; // set once the drop guard has stopped the run
        try {
            List<BookTarget> targets = staging.targets(region.code());
            counter.discovered = targets.size();
            if (targets.isEmpty()) {
                throw new IllegalStateException(
                        "no town has a MusicBrainz area ID and no person an Open Library ID; run ingest first");
            }
            log.info("Run {}: {} has {} towns and {} people to find books for", runId, region.displayName(),
                    towns(targets), targets.size() - towns(targets));

            Map<BookTarget, List<Book>> books = findBooks(targets, placeSuffix, runId, counter);
            if (books.isEmpty()) {
                // A wrong address can answer every search with nothing. That must not read as "every book disappeared".
                throw new IllegalStateException("Open Library has no book for any of the " + targets.size()
                        + " towns and people; check curiosity.openlibrary.base-url");
            }

            DropCheck drop = new DropCheck(DropGuard.BOOK_ITEM_COUNT_DROP, staging.itemsWithBooks(region.code()),
                    books.size());
            QualityCheckResult check = DropGuard.check(drop, acceptDrop);
            if (!check.passed()) {
                guardMessage = DropGuard.failureMessage(List.of(drop));
            }
            qualityChecks.saveAll(runId, List.of(check));
            if (guardMessage != null) {
                RunCounts counts = counter.snapshot();
                runs.fail(runId, counts, guardMessage);
                log.error("Run {} stopped by the drop guard, staging left unchanged: {}. It found {}", runId,
                        guardMessage, summary(targets, books));
                return new EnrichResult(runId, false, List.of(check), counts);
            }

            Set<String> targetQids = targets.stream().map(BookTarget::qid).collect(Collectors.toSet());
            counter.enriched = staging.replace(region.code(), targetQids, books, runId);
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}. {}", runId, counts, summary(targets, books));
            return new EnrichResult(runId, true, List.of(check), counts);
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

    /** @return the chosen books by target, in the order of the targets, without the targets that have none */
    private Map<BookTarget, List<Book>> findBooks(List<BookTarget> targets, String placeSuffix, long runId,
            Counter counter) {
        // Two towns can have the same name, and two people the same author ID. Each is asked for once.
        Map<String, List<Book>> answered = new HashMap<>();
        Map<BookTarget, List<Book>> found = new LinkedHashMap<>();
        for (BookTarget target : targets) {
            boolean byName = target.isTown() && target.ids().isEmpty();
            List<String> ids = byName
                    ? List.of(OpenLibraryClient.placeSubject(target.label(), placeSuffix))
                    : target.ids();
            List<Book> books = new ArrayList<>();
            for (String id : ids) {
                books.addAll(answered.computeIfAbsent(id, key -> fetch(target.isTown(), key, runId, counter)));
            }
            List<Book> chosen = target.isTown() ? selector.forTown(books, placeSuffix) : selector.forPerson(books);
            if (!chosen.isEmpty()) {
                found.put(target, chosen);
            }
        }
        return found;
    }

    private List<Book> fetch(boolean town, String id, long runId, Counter counter) {
        FetchedJson reply = town ? openLibrary.subject(id) : openLibrary.author(id);
        counter.fetched++;
        if (raw.insertIfChanged(Table.OPENLIBRARY_RESULT, reply, runId)) {
            counter.rawInserted++;
        }
        return parser.books(reply.json());
    }

    private static long towns(Collection<BookTarget> targets) {
        return targets.stream().filter(BookTarget::isTown).count();
    }

    private static String summary(List<BookTarget> targets, Map<BookTarget, List<Book>> books) {
        long towns = towns(targets);
        long townsWithBooks = towns(books.keySet());
        long linked = books.values().stream().flatMap(List::stream).map(Book::workKey).distinct().count();
        return "towns with books: %d of %d; people with books: %d of %d; books linked to them: %d".formatted(
                townsWithBooks, towns, books.size() - townsWithBooks, targets.size() - towns, linked);
    }

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int fetched;
        int rawInserted;
        int enriched;

        RunCounts snapshot() {
            return new RunCounts(discovered, fetched, rawInserted, 0, 0, 0, 0, 0, enriched);
        }
    }
}
