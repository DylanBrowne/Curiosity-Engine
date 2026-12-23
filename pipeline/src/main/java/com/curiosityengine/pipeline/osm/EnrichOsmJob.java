package com.curiosityengine.pipeline.osm;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.raw.RawOsmRepository;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

/**
 * Links the places of one region to OpenStreetMap features and stages their outlines and visit info.
 *
 * <p>Flow: record run start; load the region's current places; download the extract, unless the cache
 * has it; filter it down to the features that may be ours; store those in raw; measure, link and
 * cross-check them in memory; record the findings; run the {@link DropGuard}; <b>write</b> staging in
 * one transaction; record success; delete the region's older extracts.
 *
 * <p><b>Failure and re-runs.</b> A run that fails, or that the guard stops, leaves staging exactly as
 * it was. Only {@code run(region, true)} ({@code --accept-drop}) gets past the guard. There is no
 * job-wide transaction, so raw rows and findings that were already written stay: raw is history, and
 * the findings help to explain a stopped run. The extract stays in the cache, so the next run does not
 * download it again. If only recording the success fails, staging has been written although the run is
 * FAILED; running the job again is always safe.
 *
 * <p><b>Error messages.</b> The run log is not part of the OpenStreetMap layer, so no feature data may get
 * into it (ADR 0004, rule 2). The exception of a step that handles features can quote one, such as the
 * line that could not be read or the row that broke a constraint. For those steps the run log only names
 * the step and the kind of error. The program's own log has the rest.
 *
 * <p><b>Files.</b> Each run filters into a folder of its own in the cache directory, and deletes it
 * whatever happens. A file that cannot be deleted is only logged, because it says nothing about the data.
 */
@Component
public class EnrichOsmJob {

    public static final String JOB_NAME = "enrich-osm";
    private static final Logger log = LoggerFactory.getLogger(EnrichOsmJob.class);

    private final RegionCatalog regions;
    private final OsmProperties properties;
    private final ExtractDownloader downloader;
    private final ExtractFilter filter;
    private final OsmSnapshotReader reader;
    private final RawOsmRepository raw;
    private final OsmDistances distances;
    private final OsmLinker linker;
    private final OsmFindingRepository findings;
    private final StagedOsmRepository staging;
    private final QualityCheckRepository qualityChecks;
    private final PipelineRunRepository runs;

    EnrichOsmJob(RegionCatalog regions, OsmProperties properties, ExtractDownloader downloader, ExtractFilter filter,
            OsmSnapshotReader reader, RawOsmRepository raw, OsmDistances distances, OsmLinker linker,
            OsmFindingRepository findings, StagedOsmRepository staging, QualityCheckRepository qualityChecks,
            PipelineRunRepository runs) {
        this.regions = regions;
        this.properties = properties;
        this.downloader = downloader;
        this.filter = filter;
        this.reader = reader;
        this.raw = raw;
        this.distances = distances;
        this.linker = linker;
        this.findings = findings;
        this.staging = staging;
        this.qualityChecks = qualityChecks;
        this.runs = runs;
    }

    /**
     * Runs the job for one region and returns what it did.
     *
     * @param acceptDrop let the run write staging even if the drop guard's check fails ({@code --accept-drop})
     * @return the result; {@code written} is false when the drop guard stopped the run, which is then FAILED
     * @throws IllegalArgumentException if the region is unknown or has no extract URL (before any run is recorded)
     * @throws RuntimeException         whatever stopped the run, after it has been recorded as FAILED
     */
    public EnrichResult run(String regionCode, boolean acceptDrop) {
        Region region = regions.get(regionCode);
        URI latestExtractUrl = region.requiredOsmExtractUrl();
        long runId = runs.start(JOB_NAME, region.code());
        Counter counter = new Counter();
        String guardMessage = null; // set once the drop guard has stopped the run
        try {
            SortedMap<String, Set<String>> places = currentPlaces(region, runId);
            counter.discovered = places.size();

            ExtractFile extract = downloader.fetch(latestExtractUrl);
            OsmSnapshot snapshot = readSnapshot(extract, places, runId);
            counter.fetched = snapshot.features().size();
            long extractId = withoutQuoting("storing features in raw",
                    () -> storeRaw(region, extract, snapshot, runId, counter));

            List<CandidateLink> candidates = OsmLinker.candidates(places, snapshot.features());
            OsmDistances.Result measured = withoutQuoting("measuring distances",
                    () -> distances.measure(snapshot.features(), candidates));
            Map<String, OsmFeature> features =
                    withoutInvalidShapes(snapshot.features(), measured.invalidFeatureIds(), runId);
            LinkResult linked = linker.link(places, features, candidates, measured.distances());
            counter.rejected = linked.heldBack();
            counter.skipped = (int) linked.findings().stream()
                    .filter(finding -> finding.kind() == FindingKind.CLAIM_NOT_FOUND).count();
            logLinks(linked, runId);
            withoutQuoting("storing findings", () -> {
                findings.saveAll(runId, linked.findings());
                return null;
            });

            DropCheck drop = new DropCheck(DropGuard.OSM_LINK_COUNT_DROP, staging.shownPlaceCount(region.code()),
                    linked.shownPlaces());
            QualityCheckResult check = DropGuard.check(drop, acceptDrop);
            if (!check.passed()) {
                guardMessage = DropGuard.failureMessage(List.of(drop));
            }
            qualityChecks.saveAll(runId, List.of(check));
            if (guardMessage != null) {
                RunCounts counts = counter.snapshot();
                runs.fail(runId, counts, guardMessage);
                log.error("Run {} stopped by the drop guard, staging left unchanged: {}", runId, guardMessage);
                return new EnrichResult(runId, false, List.of(check), counts);
            }

            counter.enriched = withoutQuoting("writing staging",
                    () -> staging.replace(region.code(), extractId, features, linked.links(), runId));
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}", runId, counts);
            deleteOlderExtracts(region, extractId, extract, runId);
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

    /**
     * Runs a step that handles features. If it fails, the exception that ends the run says which step it
     * was but not what it said, because that can quote a feature. The original is kept as the cause.
     */
    private static <T> T withoutQuoting(String step, Supplier<T> action) {
        try {
            return action.get();
        } catch (RuntimeException e) {
            throw new IllegalStateException("%s failed (%s); the log has the details"
                    .formatted(step, e.getClass().getSimpleName()), e);
        }
    }

    /** The places to link, with their claimed feature IDs. Checked before the download, which is large. */
    private SortedMap<String, Set<String>> currentPlaces(Region region, long runId) {
        SortedMap<String, Set<String>> places = staging.currentPlaces(region.code());
        if (places.isEmpty()) {
            throw new IllegalStateException("region '" + region.code() + "' has no current places; run ingest first");
        }
        long claims = places.values().stream().mapToLong(Set::size).sum();
        log.info("Run {}: {} places in {}, with {} claimed OpenStreetMap IDs", runId, places.size(),
                region.displayName(), claims);
        if (claims == 0) {
            log.warn("Run {}: no place has an OpenStreetMap ID from Wikidata, so only OpenStreetMap's own tags are"
                    + " used. If this is unexpected, run ingest again: it fills the claims from raw", runId);
        }
        return places;
    }

    /**
     * Filters the extract and reads the features that may link to one of the places. The run folder is
     * only needed here, so it is gone before anything is written to the database.
     */
    private OsmSnapshot readSnapshot(ExtractFile extract, Map<String, Set<String>> places, long runId) {
        Path runDir = createRunDir(runId);
        OsmSnapshot snapshot;
        try {
            FilterPatterns.write(places.values().stream().flatMap(Set::stream).collect(Collectors.toSet()), runDir);
            filter.run(extract.path(), runDir);
            snapshot = withoutQuoting("reading the filter's output",
                    () -> reader.read(runDir, OsmLinker.wanted(places)));
        } finally {
            deleteRunDir(runDir, runId);
        }
        if (snapshot.features().isEmpty()) {
            // A broken filter or a wrong extract must not read as "every link disappeared".
            throw new IllegalStateException("no feature in " + extract.sourceUrl() + " matches any of the "
                    + places.size() + " places");
        }
        log.info("Run {}: {} features match in the snapshot of {}", runId, snapshot.features().size(),
                snapshot.snapshotAt());
        return snapshot;
    }

    /** Run IDs start again with a new database, so a folder with this name may be left from an old one. */
    private Path createRunDir(long runId) {
        Path runDir = properties.cacheDir().resolve("run-" + runId);
        try {
            FileSystemUtils.deleteRecursively(runDir);
            return Files.createDirectory(runDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot prepare the run folder " + runDir + " (" + e + ")", e);
        }
    }

    /**
     * Never throws, so that it cannot replace the exception that ended the run. A file can be locked, or
     * still be written by a container that outlived its program.
     */
    private static void deleteRunDir(Path runDir, long runId) {
        try {
            FileSystemUtils.deleteRecursively(runDir);
        } catch (IOException | RuntimeException e) {
            log.warn("Run {}: could not delete the folder {}. Delete it by hand", runId, runDir, e);
        }
    }

    /** Records which extract was used and stores the features that differ from their latest raw row. */
    private long storeRaw(Region region, ExtractFile extract, OsmSnapshot snapshot, long runId, Counter counter) {
        long extractId = raw.recordExtract(region.code(), extract.sourceUrl(), extract.md5(), snapshot.snapshotAt(),
                extract.obtainedAt(), runId);
        for (OsmFeature feature : snapshot.features().values()) {
            if (raw.insertIfChanged(feature.featureId(), feature.payload(), extractId, extract.sourceUrl(),
                    extract.obtainedAt(), runId)) {
                counter.rawInserted++;
            }
        }
        log.info("Run {}: {} features are new or changed", runId, counter.rawInserted);
        return extractId;
    }

    /**
     * Takes the shape away from features whose outline PostGIS calls invalid. Staging refuses such an
     * outline, and one bad outline must not stop the whole write. Their other tags are still useful.
     */
    private static Map<String, OsmFeature> withoutInvalidShapes(Map<String, OsmFeature> features,
            Set<String> invalidIds, long runId) {
        if (invalidIds.isEmpty()) {
            return features;
        }
        log.warn("Run {}: {} features have an invalid shape and are staged without it: {}", runId, invalidIds.size(),
                new TreeSet<>(invalidIds));
        Map<String, OsmFeature> usable = new TreeMap<>(features);
        invalidIds.forEach(id -> usable.computeIfPresent(id, (key, feature) -> feature.withoutGeometry()));
        return usable;
    }

    private static void logLinks(LinkResult linked, long runId) {
        Map<String, Long> findingsByKind = linked.findings().stream()
                .collect(Collectors.groupingBy(f -> f.kind().dbValue(), TreeMap::new, Collectors.counting()));
        log.info("Run {}: {} links shown, {} held back; findings: {}", runId,
                linked.links().size() - linked.heldBack(), linked.heldBack(), findingsByKind);
    }

    /**
     * Frees the space of extracts this region no longer uses. The run is already recorded as SUCCEEDED,
     * so nothing here may throw. A file that stays is tried again by the next run.
     *
     * <p>The cache goes by file name. If the current file was once recorded under another address, such as
     * that of a mirror, it is among the other URLs too and must be left alone.
     */
    private void deleteOlderExtracts(Region region, long currentExtractId, ExtractFile current, long runId) {
        String currentFile = "/" + current.path().getFileName();
        try {
            for (URI url : raw.otherExtractUrls(region.code(), currentExtractId)) {
                if (!url.getRawPath().endsWith(currentFile)) {
                    deleteOlderExtract(url, runId);
                }
            }
        } catch (RuntimeException e) {
            log.warn("Run {}: could not look up the older extracts, so they stay in the cache", runId, e);
        }
    }

    private void deleteOlderExtract(URI url, long runId) {
        try {
            downloader.deleteCached(url);
        } catch (RuntimeException e) {
            log.warn("Run {}: could not delete the cached copy of {}", runId, url, e);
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
