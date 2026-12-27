package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.enrich.LicensePolicy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The quality gates for a freshly built graph. The {@code BLOCKING} rules are pure functions of
 * their inputs (so their boundaries are unit-tested); {@link #run} adds the checks that need to look
 * at the new rows, and loads the rows the image license rule evaluates.
 *
 * <p>{@link #run} must be called inside the build transaction: it reads the uncommitted curated rows.
 */
@Component
public class QualityChecks {

    static final String PLACE_COUNT_DROP = "place_count_drop";
    static final String UNRESOLVED_LINK_RATIO = "unresolved_link_ratio";
    static final String ISOLATED_PLACES = "isolated_places";
    static final String HUB_TOPICS = "hub_topics";
    static final String SUMMARY = "summary";
    static final String IMAGE_LICENSE_ALLOWED = "image_license_allowed";
    static final String ENRICHMENT_COVERAGE = "enrichment_coverage";
    static final String OSM_COVERAGE = "osm_coverage";
    static final String REASONS_COVERAGE = "reasons_coverage";
    static final String SUGGESTION_COUNT_DROP = "suggestion_count_drop";
    static final String SUGGESTION_COVERAGE = "suggestion_coverage";
    static final String SUGGESTION_EXCEPTIONS_FOUND = "suggestion_exceptions_found";
    static final String CLOSED_PLACES_DUE = "closed_places_due";
    static final String WRITTEN_HOOKS = "written_hooks";

    /** A topic linked from more than this many distinct items is a hub: probably too generic to be interesting. */
    static final int HUB_IN_DEGREE = 200;

    private static final int HUB_LISTED = 10;

    private static final int IMAGE_OFFENDERS_LISTED = 10;

    private static final int MISSING_EXCEPTIONS_LISTED = 10;

    private static final int PLACES_LISTED = 10;

    /** The license fields of one {@code curated.item_image} row. */
    record ImageRow(String qid, String licenseCode, boolean attributionRequired, String artist, String credit) {}

    private final JdbcClient jdbc;
    private final LicensePolicy licensePolicy;

    public QualityChecks(JdbcClient jdbc, LicensePolicy licensePolicy) {
        this.jdbc = jdbc;
        this.licensePolicy = licensePolicy;
    }

    /**
     * New place count must stay at or above 80% of the baseline. Passes on a first build
     * (baseline 0) or when the drop was explicitly accepted. Integer arithmetic keeps the 80%
     * boundary exact.
     */
    static QualityCheckResult placeCountDrop(int baseline, int current, boolean acceptDrop) {
        return countDrop(PLACE_COUNT_DROP, baseline, current, acceptDrop);
    }

    /**
     * The same rule as {@link #placeCountDrop}, for the places that may be suggested. They can drop while the places
     * stay, for example if enrichment loses summaries, the file of written hooks loses
     * lines, or a setting of the suggestion rules is wrong.
     */
    static QualityCheckResult suggestionCountDrop(int baseline, int current, boolean acceptDrop) {
        return countDrop(SUGGESTION_COUNT_DROP, baseline, current, acceptDrop);
    }

    private static QualityCheckResult countDrop(String name, int baseline, int current, boolean acceptDrop) {
        int min = (baseline * 4 + 4) / 5; // ceil(0.8 * baseline)
        boolean passed = baseline == 0 || current >= min || acceptDrop;
        String detail = "baseline=%d current=%d min=%d acceptDrop=%b".formatted(baseline, current, min, acceptDrop);
        return new QualityCheckResult(name, Severity.BLOCKING, passed, detail);
    }

    /** At most 10% of the links from current places may point at nothing curated. */
    static QualityCheckResult unresolvedLinkRatio(int unresolved, int total) {
        boolean passed = total == 0 || (long) unresolved * 10 <= total;
        String percent = total == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * unresolved / total);
        String detail = "unresolved=%d total=%d ratio=%s max=10%%".formatted(unresolved, total, percent);
        return new QualityCheckResult(UNRESOLVED_LINK_RATIO, Severity.BLOCKING, passed, detail);
    }

    /**
     * Every image must have an allow-listed license and, when the license requires attribution, a
     * non-blank artist or credit. The enrich job already enforces this before staging; this is the
     * invariant that keeps a future bug in that path from ever promoting a licensing violation.
     * Evaluated with the configured {@link LicensePolicy}, so the build and enrich agree by construction.
     */
    static QualityCheckResult imageLicenseAllowed(List<ImageRow> rows, LicensePolicy policy) {
        List<String> offenders = new ArrayList<>();
        for (ImageRow row : rows) {
            String violation = violation(row, policy);
            if (violation != null) {
                offenders.add(row.qid() + " (" + violation + ")");
            }
        }
        String detail = "images=%d violations=%d".formatted(rows.size(), offenders.size());
        if (!offenders.isEmpty()) {
            detail += ", first offenders: " + String.join(", ",
                    offenders.subList(0, Math.min(IMAGE_OFFENDERS_LISTED, offenders.size())));
        }
        return new QualityCheckResult(IMAGE_LICENSE_ALLOWED, Severity.BLOCKING, offenders.isEmpty(), detail);
    }

    /** Why {@code row} breaks the license rules, or null if it does not. */
    private static String violation(ImageRow row, LicensePolicy policy) {
        if (!policy.allows(row.licenseCode())) {
            return "license " + row.licenseCode();
        }
        if (row.attributionRequired() && isBlank(row.artist()) && isBlank(row.credit())) {
            return "attribution missing";
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Informational: the share of places and of topics with a summary and with an image. */
    static QualityCheckResult enrichmentCoverage(GraphStats stats) {
        String detail = "places: summary=%s image=%s; topics: summary=%s image=%s".formatted(
                share(stats.placesWithSummary(), stats.places()), share(stats.placesWithImage(), stats.places()),
                share(stats.topicsWithSummary(), stats.topics()), share(stats.topicsWithImage(), stats.topics()));
        return new QualityCheckResult(ENRICHMENT_COVERAGE, Severity.INFO, true, detail);
    }

    /** Informational: the share of places with an OpenStreetMap link, an outline and visit info to show. */
    static QualityCheckResult osmCoverage(GraphStats stats) {
        String detail = "places: link=%s outline=%s visit_info=%s".formatted(
                share(stats.osm().placesWithLink(), stats.places()),
                share(stats.osm().placesWithOutline(), stats.places()),
                share(stats.osm().placesWithVisitInfo(), stats.places()));
        return new QualityCheckResult(OSM_COVERAGE, Severity.INFO, true, detail);
    }

    /**
     * Informational: the share of places with a music moment, with a main hook by kind and with books, and of topics
     * with books. Also how many history hooks were left out, and why.
     */
    static QualityCheckResult reasonsCoverage(GraphStats stats) {
        ReasonStats reasons = stats.reasons();
        int written = stats.writtenHooks().published();
        String detail = ("places: moments=%s hook=%s (music=%d, history=%d, written=%d) books=%s; topics: books=%s; "
                + "stories left out: unapproved=%d stale=%d").formatted(
                share(reasons.placesWithMoments(), stats.places()),
                share(reasons.musicHooks() + reasons.historyHooks() + written, stats.places()),
                reasons.musicHooks(),
                reasons.historyHooks(),
                written,
                share(reasons.placesWithBooks(), stats.places()),
                share(reasons.topicsWithBooks(), stats.topics()),
                reasons.unapprovedStories(),
                reasons.staleStories());
        return new QualityCheckResult(REASONS_COVERAGE, Severity.INFO, true, detail);
    }

    /** Informational: how many places may be suggested, and how many each rule left out. */
    static QualityCheckResult suggestionCoverage(GraphStats stats) {
        SuggestionStats suggestions = stats.suggestions();
        String leftOut = suggestions.dropped().entrySet().stream()
                .map(e -> e.getKey().dbValue() + "=" + e.getValue())
                .collect(Collectors.joining(" "));
        String detail = "suggested=%d; left out: %s".formatted(suggestions.suggested(), leftOut);
        return new QualityCheckResult(SUGGESTION_COVERAGE, Severity.INFO, true, detail);
    }

    /**
     * Every exception must match an item: if Wikidata merges one into another ID, the place would come back without
     * anyone knowing. {@code suggestion_coverage} counts each place under the first rule that drops it, so the detail
     * also says how many entries of the list an earlier rule dropped. An exception that is a topic counts as found,
     * but under neither of the two numbers, because the rules read places only.
     */
    static QualityCheckResult suggestionExceptionsFound(GraphStats stats) {
        SuggestionStats suggestions = stats.suggestions();
        List<String> missing = suggestions.exceptionsNotFound();
        String detail = "listed=%d found=%d; left out by this list=%d, by an earlier rule=%d".formatted(
                suggestions.exceptionsListed(), suggestions.exceptionsListed() - missing.size(),
                suggestions.dropped().get(SuggestionRules.DroppedBy.EXCEPTION),
                suggestions.exceptionsDroppedEarlier());
        if (!missing.isEmpty()) {
            detail += "; not in the graph: " + String.join(", ",
                    missing.subList(0, Math.min(MISSING_EXCEPTIONS_LISTED, missing.size())));
        }
        return new QualityCheckResult(SUGGESTION_EXCEPTIONS_FOUND, Severity.WARNING, missing.isEmpty(), detail);
    }

    /**
     * Every written hook must still fit its summary, and somebody must have read every place that has a summary and that
     * no other rule leaves out. An {@code ingest} can break both. Then there is something to read, but the graph is fine.
     */
    static QualityCheckResult writtenHooks(GraphStats stats) {
        WrittenHookStats written = stats.writtenHooks();
        String leftOut = written.leftOut().entrySet().stream()
                .map(e -> e.getKey().name().toLowerCase(Locale.ROOT) + "=" + countAndNames(e.getValue()))
                .collect(Collectors.joining(" "));
        boolean passed = written.withoutLine().isEmpty()
                && written.leftOut().values().stream().allMatch(List::isEmpty);
        String detail = "published=%d; places nobody has read yet=%s; left out: %s".formatted(
                written.published(), countAndNames(written.withoutLine()), leftOut);
        return new QualityCheckResult(WRITTEN_HOOKS, Severity.WARNING, passed, detail);
    }

    /**
     * A place that is closed for now has a date on which somebody should find out whether it is open again. Until somebody
     * writes that into the file, it stays out: a date alone opens no door.
     */
    static QualityCheckResult closedPlacesDue(GraphStats stats, LocalDate today) {
        Map<String, LocalDate> closed = stats.suggestions().closedForNow();
        List<String> due = closed.entrySet().stream()
                .filter(place -> !place.getValue().isAfter(today))
                .map(Map.Entry::getKey).sorted().toList();
        String detail = "closed for now=%d; time to look again=%s".formatted(closed.size(), countAndNames(due));
        return new QualityCheckResult(CLOSED_PLACES_DUE, Severity.WARNING, due.isEmpty(), detail);
    }

    private static String countAndNames(List<String> qids) {
        if (qids.isEmpty()) {
            return "0";
        }
        String more = qids.size() > PLACES_LISTED ? ", ..." : "";
        return qids.size() + " ("
                + String.join(", ", qids.subList(0, Math.min(PLACES_LISTED, qids.size()))) + more + ")";
    }

    private static String share(int part, int whole) {
        String percent = whole == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
        return "%d/%d (%s)".formatted(part, whole, percent);
    }

    /** All checks, in a stable order. Reads the curated rows of the current (uncommitted) transaction. */
    public List<QualityCheckResult> run(GraphStats stats, Baseline baseline, boolean acceptDrop,
            Long latestIngestRunId) {
        return List.of(
                placeCountDrop(baseline.places(), stats.places(), acceptDrop),
                unresolvedLinkRatio(stats.linksUnresolved(), stats.linksTotal()),
                isolatedPlaces(stats.places()),
                hubTopics(),
                summary(stats, latestIngestRunId),
                imageLicenseAllowed(imageRows(), licensePolicy),
                enrichmentCoverage(stats),
                osmCoverage(stats),
                reasonsCoverage(stats),
                suggestionCountDrop(baseline.suggestions(), stats.suggestions().suggested(), acceptDrop),
                suggestionCoverage(stats),
                suggestionExceptionsFound(stats),
                closedPlacesDue(stats, LocalDate.now()),
                writtenHooks(stats));
    }

    private List<ImageRow> imageRows() {
        return jdbc.sql("""
                select qid, license_code, attribution_required, artist, credit
                from curated.item_image
                order by qid
                """).query((rs, n) -> new ImageRow(rs.getString("qid"), rs.getString("license_code"),
                        rs.getBoolean("attribution_required"), rs.getString("artist"), rs.getString("credit")))
                .list();
    }

    private QualityCheckResult isolatedPlaces(int places) {
        int isolated = jdbc.sql("""
                select count(*) from curated.item i
                where i.kind = 'place'
                  and not exists (select 1 from curated.edge e where e.src_qid = i.qid)
                  and not exists (select 1 from curated.edge e where e.dst_qid = i.qid)
                """).query(Integer.class).single();
        String share = places == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * isolated / places);
        return new QualityCheckResult(ISOLATED_PLACES, Severity.WARNING, isolated == 0,
                "isolated=%d places=%d share=%s".formatted(isolated, places, share));
    }

    private QualityCheckResult hubTopics() {
        List<String> hubs = jdbc.sql("""
                select e.dst_qid || ':' || count(distinct e.src_qid) as hub
                from curated.edge e
                join curated.item t on t.qid = e.dst_qid and t.kind = 'topic'
                group by e.dst_qid
                having count(distinct e.src_qid) > :min
                order by count(distinct e.src_qid) desc, e.dst_qid
                limit :limit
                """).param("min", HUB_IN_DEGREE).param("limit", HUB_LISTED).query(String.class).list();
        String detail = hubs.isEmpty()
                ? "no topic with in-degree > " + HUB_IN_DEGREE
                : "in-degree > %d, top offenders (qid:in-degree): %s".formatted(HUB_IN_DEGREE,
                        hubs.stream().collect(Collectors.joining(", ")));
        return new QualityCheckResult(HUB_TOPICS, Severity.WARNING, hubs.isEmpty(), detail);
    }

    private static QualityCheckResult summary(GraphStats stats, Long latestIngestRunId) {
        String detail = "places=%d topics=%d edgesByType=%s linksTotal=%d linksUnresolved=%d latestIngestRunId=%s"
                .formatted(stats.places(), stats.topics(), stats.edgesByType(), stats.linksTotal(),
                        stats.linksUnresolved(), latestIngestRunId);
        return new QualityCheckResult(SUMMARY, Severity.INFO, true, detail);
    }
}
