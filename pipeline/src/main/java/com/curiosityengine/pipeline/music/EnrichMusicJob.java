package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.ingest.NeighborResult;
import com.curiosityengine.pipeline.ingest.TopicStager;
import com.curiosityengine.pipeline.music.VenueRecord.ReleaseLink;
import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.raw.RawJsonStore;
import com.curiosityengine.pipeline.raw.RawJsonStore.Table;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.wikidata.ArtistItem;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stages the music moments of one region's places, the artists in them, and when venues closed.
 *
 * <p>Flow: record run start; load the MusicBrainz IDs of the region's current places; fetch every venue, then
 * every release that a venue links to, and store them in raw; find each place's moments, look up their artists
 * in Wikidata and choose the best, all in memory; run the {@link DropGuard}; <b>write</b> staging: first the
 * chosen artists as topics, then moments and closing dates in one transaction; record success.
 *
 * <p><b>Records that do not come.</b> MusicBrainz often refuses requests when it is busy, even after many tries.
 * So a venue or release that still fails after the retries is <em>skipped</em>: its latest raw row is used, if
 * there is one. One that MusicBrainz says it does not have (404) is <em>gone</em>, and its raw row is not used.
 * As soon as more than {@value #MAX_SKIPPED_PERCENT}% of the venues or of the releases are skipped, the run
 * fails without asking for the rest: during an outage that could take an hour. It also fails if no venue has a
 * usable record, even with {@code --accept-drop}.
 *
 * <p><b>Failure and re-runs.</b> A run that fails before the write, or that the guard stops, leaves staging
 * exactly as it was. Only {@code run(region, true)} ({@code --accept-drop}) gets past the guard. There is no
 * job-wide transaction: raw rows stay, and if the last write fails, the new topics stay too. They do no harm,
 * because the graph only takes topics that a place links to. Running the job again is always safe.
 */
@Component
public class EnrichMusicJob {

    public static final String JOB_NAME = "enrich-music";
    private static final int MAX_SKIPPED_PERCENT = 25;
    private static final Logger log = LoggerFactory.getLogger(EnrichMusicJob.class);

    private final RegionCatalog regions;
    private final StagedMusicRepository staging;
    private final RawJsonStore raw;
    private final MomentBuilder builder;
    private final MomentSelector selector;
    private final WikidataClient wikidata;
    private final TopicStager topics;
    private final QualityCheckRepository qualityChecks;
    private final PipelineRunRepository runs;
    private final RecordType<VenueRecord> venueType;
    private final RecordType<ReleaseRecord> releaseType;

    EnrichMusicJob(RegionCatalog regions, StagedMusicRepository staging, MusicBrainzClient musicBrainz,
            RawJsonStore raw, VenueParser parser, MomentBuilder builder, MomentSelector selector,
            WikidataClient wikidata, TopicStager topics, QualityCheckRepository qualityChecks,
            PipelineRunRepository runs) {
        this.regions = regions;
        this.staging = staging;
        this.raw = raw;
        this.builder = builder;
        this.selector = selector;
        this.wikidata = wikidata;
        this.topics = topics;
        this.qualityChecks = qualityChecks;
        this.runs = runs;
        this.venueType = new RecordType<>("venue", Table.MUSICBRAINZ_VENUE, musicBrainz::venue, parser::venue);
        this.releaseType =
                new RecordType<>("release", Table.MUSICBRAINZ_RELEASE, musicBrainz::release, parser::release);
    }

    /**
     * Runs the job for one region and returns what it did.
     *
     * @param acceptDrop let the run write staging even if the drop guard's check fails ({@code --accept-drop})
     * @return the result; {@code written} is false when the drop guard stopped the run, which is then FAILED
     * @throws IllegalArgumentException if the region is unknown (before any run is recorded)
     * @throws RuntimeException         whatever stopped the run, after it has been recorded as FAILED
     */
    public EnrichResult run(String regionCode, boolean acceptDrop) {
        Region region = regions.get(regionCode);
        long runId = runs.start(JOB_NAME, region.code());
        Counter counter = new Counter();
        String guardMessage = null; // set once the drop guard has stopped the run
        try {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            SortedMap<String, List<String>> places = staging.venues(region.code());
            SortedSet<String> venueIds = places.values().stream().flatMap(List::stream)
                    .collect(Collectors.toCollection(TreeSet::new));
            counter.discovered = venueIds.size();
            if (places.isEmpty()) {
                throw new IllegalStateException("no place has a MusicBrainz ID; run ingest first");
            }
            log.info("Run {}: {} places in {} have {} MusicBrainz venues", runId, places.size(),
                    region.displayName(), venueIds.size());

            Records<VenueRecord> venues = fetch(venueType, venueIds, runId, counter);
            if (venues.byId().isEmpty()) {
                // A wrong address answers 404 for every venue. That must not read as "every moment disappeared".
                throw new IllegalStateException("none of the " + venueIds.size() + " MusicBrainz venues has a usable"
                        + " record; check curiosity.musicbrainz.api-url");
            }
            Records<ReleaseRecord> releases = fetch(releaseType, linkedReleases(venues), runId, counter);

            SortedMap<String, List<Moment>> candidates = new TreeMap<>();
            places.forEach((qid, ids) ->
                    candidates.put(qid, builder.candidates(venues.of(ids), releases.byId(), today)));
            // The choice depends on what Wikidata knows of every artist, not only of those chosen in the end.
            Map<String, ArtistItem> artists = wikidata.artistItems(artistIds(candidates.values()));
            SortedMap<String, List<Moment>> moments = choose(candidates, artists);
            Map<String, String> artistQids = itemsOfArtists(moments, artists);
            SortedSet<String> artistItems = new TreeSet<>(artistQids.values());

            DropCheck drop = new DropCheck(DropGuard.MUSIC_PLACE_COUNT_DROP,
                    staging.placesWithMoments(region.code()), moments.size());
            QualityCheckResult check = DropGuard.check(drop, acceptDrop);
            if (!check.passed()) {
                guardMessage = DropGuard.failureMessage(List.of(drop));
            }
            qualityChecks.saveAll(runId, List.of(check));
            if (guardMessage != null) {
                RunCounts counts = counter.snapshot();
                runs.fail(runId, counts, guardMessage);
                log.error("Run {} stopped by the drop guard, staging left unchanged: {}. It found {}", runId,
                        guardMessage,
                                summary(moments, "artists with a Wikidata item: " + artistItems.size(),
                                        venues, releases));
                return new EnrichResult(runId, false, List.of(check), counts);
            }

            NeighborResult staged = topics.stage(artistItems, runId);
            counter.add(staged);
            if (staged.rejected() + staged.skipped() > 0) {
                log.warn("Run {}: of {} artists with a Wikidata item, {} rejected, {} missing. Their moments stay,"
                        + " without a link", runId, artistItems.size(), staged.rejected(), staged.skipped());
            }
            // Not topicsStaged, which leaves out the artists whose topic was already there.
            int linked = artistItems.size() - staged.rejected() - staged.skipped();
            counter.enriched = staging.replace(region.code(), moments, artistQids, closingDates(places, venues), runId);
            RunCounts counts = counter.snapshot();
            runs.succeed(runId, counts);
            log.info("Run {} succeeded: {}. {}", runId, counts,
                    summary(moments, "artists linked: " + linked, venues, releases));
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
     * Asks MusicBrainz for each record once, in order, and stores it in raw. What is returned is then read from
     * raw, so a skipped record is there too if an earlier run stored it.
     *
     * @throws IllegalStateException as soon as more than {@value #MAX_SKIPPED_PERCENT}% are skipped
     */
    private <T> Records<T> fetch(RecordType<T> type, SortedSet<String> ids, long runId, Counter counter) {
        int skipped = 0;
        Set<String> gone = new TreeSet<>();
        for (String id : ids) {
            Optional<FetchedJson> answer;
            try {
                answer = type.lookup().apply(id);
            } catch (UpstreamException e) {
                skipped++;
                counter.skipped++;
                log.warn("Run {}: skipped {} {}; its latest raw row is used, if any: {}", runId, type.name(), id,
                        e.getMessage());
                if (skipped * 100 > ids.size() * MAX_SKIPPED_PERCENT) {
                    throw new IllegalStateException(
                            "gave up: %d of %d MusicBrainz %ss could not be fetched, more than %d%%"
                                    .formatted(skipped, ids.size(), type.name(), MAX_SKIPPED_PERCENT), e);
                }
                continue;
            }
            counter.fetched++;
            if (answer.isEmpty()) {
                gone.add(id);
            } else if (raw.insertIfChanged(type.table(), answer.get(), runId)) {
                counter.rawInserted++;
            }
        }
        log.info("Run {}: asked for {} {}s: {} skipped, {} gone {}", runId, ids.size(), type.name(), skipped,
                gone.size(), gone);

        Map<String, T> byId = new HashMap<>();
        raw.latestPayloads(type.table(), ids.stream().filter(id -> !gone.contains(id)).toList())
                .forEach((id, json) -> byId.put(id, type.parser().apply(id, json)));
        return new Records<>(byId, gone, skipped);
    }

    private static SortedSet<String> linkedReleases(Records<VenueRecord> venues) {
        return venues.byId().values().stream()
                .flatMap(venue -> venue.releases().stream())
                .map(ReleaseLink::mbid)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static SortedSet<String> artistIds(Collection<List<Moment>> moments) {
        return credits(moments).map(Credit::artistMbid).collect(Collectors.toCollection(TreeSet::new));
    }

    /** The credits of all moments that have one. */
    private static Stream<Credit> credits(Collection<List<Moment>> moments) {
        return moments.stream().flatMap(List::stream).map(Moment::credit).filter(Objects::nonNull);
    }

    /** @return the chosen moments by place, without the places that have none */
    private SortedMap<String, List<Moment>> choose(Map<String, List<Moment>> candidates,
            Map<String, ArtistItem> artists) {
        SortedMap<String, List<Moment>> chosen = new TreeMap<>();
        candidates.forEach((qid, ofPlace) -> {
            List<Moment> best = selector.select(ofPlace, artists);
            if (!best.isEmpty()) {
                chosen.put(qid, best);
            }
        });
        return chosen;
    }

    /** @return MusicBrainz ID to QID, for the artists of these moments that have a Wikidata item */
    private static Map<String, String> itemsOfArtists(Map<String, List<Moment>> moments,
            Map<String, ArtistItem> artists) {
        return artistIds(moments.values()).stream().filter(artists::containsKey)
                .collect(Collectors.toMap(Function.identity(), id -> artists.get(id).qid()));
    }

    private static Map<String, VenueEnd> closingDates(Map<String, List<String>> places, Records<VenueRecord> venues) {
        Map<String, VenueEnd> ends = new HashMap<>();
        places.forEach((qid, ids) -> closingDate(ids, venues).ifPresent(end -> ends.put(qid, end)));
        return ends;
    }

    /**
     * When the last of a place's venues closed. Venues that are gone do not count.
     *
     * @return empty if one of them is open, or may be because we have no record of it, or if no record has a date
     */
    private static Optional<VenueEnd> closingDate(List<String> venueIds, Records<VenueRecord> venues) {
        List<VenueRecord> known = venues.of(venueIds);
        boolean allKnown = venueIds.stream()
                .allMatch(id -> venues.byId().containsKey(id) || venues.gone().contains(id));
        if (!allKnown || !known.stream().allMatch(VenueRecord::ended)) {
            return Optional.empty();
        }
        // As text, a day in 1968 comes after just "1968", so of two dates that agree the more exact one is used.
        return known.stream().filter(venue -> venue.endedOn() != null)
                .max(Comparator.comparing(VenueRecord::endedOn))
                .map(venue -> new VenueEnd(venue.endedOn(), MomentBuilder.SITE + "place/" + venue.mbid()));
    }

    /** @param artists what can be said about them, which depends on whether they were staged */
    private static String summary(Map<String, List<Moment>> moments, String artists, Records<VenueRecord> venues,
            Records<ReleaseRecord> releases) {
        Map<MomentKind, Long> byKind = moments.values().stream().flatMap(List::stream).collect(
                Collectors.groupingBy(Moment::kind, () -> new EnumMap<>(MomentKind.class), Collectors.counting()));
        return "places with moments: %d %s; %s; venues skipped: %d; venues gone: %d; releases skipped: %d".formatted(
                moments.size(), byKind, artists, venues.skipped(), venues.gone().size(), releases.skipped());
    }

    /** One of the two kinds of record we read from MusicBrainz, and how to get, keep and read it. */
    private record RecordType<T>(String name, Table table, Function<String, Optional<FetchedJson>> lookup,
            BiFunction<String, String, T> parser) {}

    /**
     * What we know after asking for all records of one kind.
     *
     * @param byId    the usable records by the ID we asked for. One that was skipped and never stored is in neither
     *                this nor {@code gone}.
     * @param gone    the IDs that MusicBrainz has no record for
     * @param skipped how many could not be fetched
     */
    private record Records<T>(Map<String, T> byId, Set<String> gone, int skipped) {

        /** The usable records among these, in the order of the IDs. */
        List<T> of(List<String> ids) {
            return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        }
    }

    /** Mutable tally for one run; snapshots are immutable {@link RunCounts}. */
    private static final class Counter {
        int discovered;
        int fetched;
        int rawInserted;
        int rejected;
        int skipped;
        int topicsStaged;
        int enriched;

        /** Leaves out the artists fetched and not found, because those two counts are about MusicBrainz. */
        void add(NeighborResult artists) {
            rawInserted += artists.rawInserted();
            rejected += artists.rejected();
            topicsStaged += artists.topicsStaged();
        }

        RunCounts snapshot() {
            return new RunCounts(discovered, fetched, rawInserted, 0, rejected, skipped, 0, topicsStaged, enriched);
        }
    }
}
