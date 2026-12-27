package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.enrich.EnrichProperties;
import com.curiosityengine.pipeline.enrich.LicensePolicy;
import com.curiosityengine.pipeline.graph.QualityChecks.ImageRow;
import com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy;
import com.curiosityengine.pipeline.graph.WrittenHookCheck.Problem;
import java.util.ArrayList;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class QualityChecksTest {

    private static final OsmStats NO_OSM = new OsmStats(0, 0, 0);
    private static final ReasonStats NO_REASONS = new ReasonStats(0, 0, 0, 0, 0, 0, 0);
    private static final WrittenHookStats NO_WRITTEN_HOOKS = new WrittenHookStats(0, new TreeMap<>(), List.of());
    private static final SuggestionStats NO_SUGGESTIONS = suggestions(0, 0, 0, 0, 0, 0);

    /** The default allow-list (PD, CC0, CC BY, CC BY-SA, ported versions included). */
    private final LicensePolicy policy = new LicensePolicy(new EnrichProperties(800, List.of(
            "^pd$", "^cc0$", "^cc-by-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
                    "^cc-by-sa-\\d+(\\.\\d+)?(-[a-z]{2,})?$"), List.of()));

    @Test
    void dropPassesOnFirstBuild() {
        QualityCheckResult result = QualityChecks.placeCountDrop(0, 0, false);

        assertThat(result.passed()).isTrue();
        assertThat(result.name()).isEqualTo("place_count_drop");
        assertThat(result.severity()).isEqualTo(Severity.BLOCKING);
    }

    @Test
    void dropAtExactly80PercentPasses() {
        assertThat(QualityChecks.placeCountDrop(1000, 800, false).passed()).isTrue();
    }

    @Test
    void dropBelow80PercentFails() {
        QualityCheckResult result = QualityChecks.placeCountDrop(1000, 799, false);

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).contains("baseline=1000", "current=799", "min=800", "acceptDrop=false");
    }

    @Test
    void acceptDropOverrides() {
        assertThat(QualityChecks.placeCountDrop(1000, 100, true).passed()).isTrue();
    }

    @Test
    void firstBuildWithSuggestionsPasses() {
        QualityCheckResult result = QualityChecks.suggestionCountDrop(0, 0, false);

        assertThat(result.passed()).isTrue();
        assertThat(result.name()).isEqualTo("suggestion_count_drop");
        assertThat(result.severity()).isEqualTo(Severity.BLOCKING);
    }

    @Test
    void suggestionDropAtExactly80PercentPasses() {
        assertThat(QualityChecks.suggestionCountDrop(1000, 800, false).passed()).isTrue();
    }

    @Test
    void suggestionDropBelow80PercentBlocks() {
        QualityCheckResult result = QualityChecks.suggestionCountDrop(1000, 799, false);

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).isEqualTo("baseline=1000 current=799 min=800 acceptDrop=false");
    }

    @Test
    void acceptDropLetsSuggestionsPass() {
        assertThat(QualityChecks.suggestionCountDrop(1000, 100, true).passed()).isTrue();
    }

    @Test
    void suggestionCoverageSaysWhatWasLeftOut() {
        GraphStats stats = new GraphStats(30, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS,
                suggestions(10, 6, 5, 4, 3, 2), NO_WRITTEN_HOOKS);

        QualityCheckResult result = QualityChecks.suggestionCoverage(stats);

        assertThat(result.name()).isEqualTo("suggestion_coverage");
        assertThat(result.severity()).isEqualTo(Severity.INFO);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "suggested=10; left out: nothing_to_show=6 school=5 gone=4 closed=3 exception=2 "
                        + "no_destination=0 unknown=0 closed_for_now=0 not_read=0");
    }

    private static SuggestionStats suggestions(int suggested, int nothingToShow, int school, int gone, int closed,
            int exception) {
        return new SuggestionStats(suggested, new TreeMap<>(Map.of(
                DroppedBy.NOTHING_TO_SHOW, nothingToShow, DroppedBy.SCHOOL, school, DroppedBy.GONE, gone,
                DroppedBy.CLOSED, closed, DroppedBy.EXCEPTION, exception)), List.of(), Map.of(), 0, List.of(), 0);
    }

    @Test
    void allExceptionsFoundPasses() {
        QualityCheckResult result = QualityChecks.suggestionExceptionsFound(exceptions(94, List.of(), 80, 14));

        assertThat(result.name()).isEqualTo("suggestion_exceptions_found");
        assertThat(result.severity()).isEqualTo(Severity.WARNING);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "listed=94 found=94; left out by this list=80, by an earlier rule=14");
    }

    @Test
    void missingExceptionWarns() {
        QualityCheckResult result = QualityChecks.suggestionExceptionsFound(
                exceptions(94, List.of("Q1", "Q2"), 78, 14));

        assertThat(result.severity()).isEqualTo(Severity.WARNING);
        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).isEqualTo(
                "listed=94 found=92; left out by this list=78, by an earlier rule=14; not in the graph: Q1, Q2");
    }

    @Test
    void missingExceptionsListAtMostTen() {
        List<String> missing = IntStream.rangeClosed(101, 112).mapToObj(i -> "Q" + i).toList();

        QualityCheckResult result = QualityChecks.suggestionExceptionsFound(exceptions(12, missing, 0, 0));

        assertThat(result.detail()).endsWith(
                "; not in the graph: Q101, Q102, Q103, Q104, Q105, Q106, Q107, Q108, Q109, Q110");
    }

    private static GraphStats exceptions(int listed, List<String> notFound, int byList, int earlier) {
        SuggestionStats suggestions = new SuggestionStats(0,
                new TreeMap<>(Map.of(DroppedBy.EXCEPTION, byList)), List.of(), Map.of(), listed, notFound, earlier);
        return new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, suggestions,
                NO_WRITTEN_HOOKS);
    }

    /** The day itself counts: whoever wrote the date expected the place to be open then. */
    @Test
    void closedPlacesWarnWhenTheirDateHasCome() {
        LocalDate today = LocalDate.of(2027, 6, 30);

        QualityCheckResult due = QualityChecks.closedPlacesDue(closed(Map.of(
                "Q1", today.plusDays(1), "Q3", today, "Q2", today.minusYears(1))), today);
        QualityCheckResult later = QualityChecks.closedPlacesDue(closed(Map.of("Q1", today.plusDays(1))), today);

        assertThat(due.name()).isEqualTo("closed_places_due");
        assertThat(due.severity()).isEqualTo(Severity.WARNING);
        assertThat(due.passed()).isFalse();
        assertThat(due.detail()).isEqualTo("closed for now=3; time to look again=2 (Q2, Q3)");
        assertThat(later.passed()).isTrue();
        assertThat(later.detail()).isEqualTo("closed for now=1; time to look again=0");
    }

    private static GraphStats closed(Map<String, LocalDate> closedForNow) {
        SuggestionStats suggestions = new SuggestionStats(0, new TreeMap<>(), List.of(), closedForNow, 0, List.of(), 0);
        return new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, suggestions,
                NO_WRITTEN_HOOKS);
    }

    @Test
    void unresolvedRatioBoundaries() {
        assertThat(QualityChecks.unresolvedLinkRatio(10, 100).passed()).isTrue();
        assertThat(QualityChecks.unresolvedLinkRatio(11, 100).passed()).isFalse();
        assertThat(QualityChecks.unresolvedLinkRatio(0, 0).passed()).isTrue();
        assertThat(QualityChecks.unresolvedLinkRatio(11, 100).severity()).isEqualTo(Severity.BLOCKING);
    }

    @Test
    void imageLicenseAllowedPasses() {
        List<ImageRow> rows = List.of(
                new ImageRow("Q1", "CC-BY-SA-3.0-de", true, "Jane Doe", null),
                new ImageRow("Q2", "cc0", true, null, "Own work"),
                new ImageRow("Q3", "pd", false, null, null));

        QualityCheckResult result = QualityChecks.imageLicenseAllowed(rows, policy);

        assertThat(result.name()).isEqualTo("image_license_allowed");
        assertThat(result.severity()).isEqualTo(Severity.BLOCKING);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).contains("images=3", "violations=0");
    }

    @Test
    void imageLicenseAllowedPassesWithNoImages() {
        assertThat(QualityChecks.imageLicenseAllowed(List.of(), policy).passed()).isTrue();
    }

    @Test
    void imageLicenseAllowedFailsOnDisallowedLicenseOrMissingAttribution() {
        List<ImageRow> rows = List.of(
                new ImageRow("Q1", "cc-by-sa-4.0", true, "Jane Doe", null),
                new ImageRow("Q2", "cc-by-nc-2.0", false, null, null),
                new ImageRow("Q3", "cc-by-4.0", true, "  ", ""),
                new ImageRow("Q4", "gfdl", true, "Jane Doe", null));

        QualityCheckResult result = QualityChecks.imageLicenseAllowed(rows, policy);

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).contains("images=4", "violations=3", "Q2", "Q3", "Q4").doesNotContain("Q1 (");
    }

    @Test
    void imageLicenseAllowedListsAtMostTenOffenders() {
        List<ImageRow> rows = new ArrayList<>();
        IntStream.rangeClosed(1, 12).forEach(i -> rows.add(new ImageRow("Q" + (100 + i), "gfdl", false, null, null)));

        QualityCheckResult result = QualityChecks.imageLicenseAllowed(rows, policy);

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).contains("violations=12", "Q101", "Q110").doesNotContain("Q111", "Q112");
    }

    @Test
    void enrichmentCoverageIsInfoAndReportsShares() {
        GraphStats stats = new GraphStats(8, 4, Map.of(), 0, 0, 4, 3, 3, 2, 1, 1, NO_OSM, NO_REASONS, NO_SUGGESTIONS,
                NO_WRITTEN_HOOKS);

        QualityCheckResult result = QualityChecks.enrichmentCoverage(stats);

        assertThat(result.name()).isEqualTo("enrichment_coverage");
        assertThat(result.severity()).isEqualTo(Severity.INFO);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "places: summary=3/8 (37.5%) image=2/8 (25.0%); topics: summary=1/4 (25.0%) image=1/4 (25.0%)");
    }

    @Test
    void enrichmentCoverageOnEmptyGraph() {
        GraphStats stats = new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, NO_SUGGESTIONS,
                NO_WRITTEN_HOOKS);

        assertThat(QualityChecks.enrichmentCoverage(stats).detail()).isEqualTo(
                "places: summary=0/0 (n/a) image=0/0 (n/a); topics: summary=0/0 (n/a) image=0/0 (n/a)");
    }

    @Test
    void osmCoverageReportsShares() {
        GraphStats stats = new GraphStats(8, 4, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, new OsmStats(4, 3, 1),
                NO_REASONS, NO_SUGGESTIONS, NO_WRITTEN_HOOKS);

        QualityCheckResult result = QualityChecks.osmCoverage(stats);

        assertThat(result.name()).isEqualTo("osm_coverage");
        assertThat(result.severity()).isEqualTo(Severity.INFO);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo("places: link=4/8 (50.0%) outline=3/8 (37.5%) visit_info=1/8 (12.5%)");
    }

    @Test
    void osmCoverageOnEmptyGraph() {
        GraphStats stats = new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, NO_SUGGESTIONS,
                NO_WRITTEN_HOOKS);

        QualityCheckResult result = QualityChecks.osmCoverage(stats);

        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo("places: link=0/0 (n/a) outline=0/0 (n/a) visit_info=0/0 (n/a)");
    }

    @Test
    void reasonsCoverageReportsShares() {
        GraphStats stats = new GraphStats(8, 4, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM,
                new ReasonStats(3, 2, 4, 1, 3, 6, 5), NO_SUGGESTIONS,
                new WrittenHookStats(1, new TreeMap<>(), List.of()));

        QualityCheckResult result = QualityChecks.reasonsCoverage(stats);

        assertThat(result.name()).isEqualTo("reasons_coverage");
        assertThat(result.severity()).isEqualTo(Severity.INFO);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "places: moments=3/8 (37.5%) hook=6/8 (75.0%) (music=2, history=3, written=1) books=4/8 (50.0%);"
                        + " topics: books=1/4 (25.0%); stories left out: unapproved=6 stale=5");
    }

    @Test
    void reasonsCoverageOnEmptyGraph() {
        GraphStats stats = new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, NO_SUGGESTIONS,
                NO_WRITTEN_HOOKS);

        QualityCheckResult result = QualityChecks.reasonsCoverage(stats);

        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "places: moments=0/0 (n/a) hook=0/0 (n/a) (music=0, history=0, written=0) books=0/0 (n/a);"
                        + " topics: books=0/0 (n/a); stories left out: unapproved=0 stale=0");
    }

    @Test
    void writtenHooksPassWhenAllFitAndEveryPlaceWasRead() {
        QualityCheckResult result = QualityChecks.writtenHooks(
                written(new WrittenHookStats(7, new TreeMap<>(), List.of())));

        assertThat(result.name()).isEqualTo("written_hooks");
        assertThat(result.severity()).isEqualTo(Severity.WARNING);
        assertThat(result.passed()).isTrue();
        assertThat(result.detail()).isEqualTo(
                "published=7; places nobody has read yet=0; left out: quote=0 number=0 name=0");
    }

    @Test
    void writtenHooksWarnAboutHooksLeftOut() {
        List<String> many = IntStream.rangeClosed(101, 111).mapToObj(i -> "Q" + i).toList();
        QualityCheckResult result = QualityChecks.writtenHooks(written(new WrittenHookStats(7,
                new TreeMap<>(Map.of(Problem.QUOTE, many, Problem.NAME, List.of("Q3"))), List.of())));

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).isEqualTo("published=7; places nobody has read yet=0; left out: "
                + "quote=11 (Q101, Q102, Q103, Q104, Q105, Q106, Q107, Q108, Q109, Q110, ...) number=0 name=1 (Q3)");
    }

    @Test
    void writtenHooksWarnAboutPlacesNobodyHasRead() {
        QualityCheckResult result = QualityChecks.writtenHooks(
                written(new WrittenHookStats(7, new TreeMap<>(), List.of("Q5", "Q4"))));

        assertThat(result.passed()).isFalse();
        assertThat(result.detail()).contains("places nobody has read yet=2 (Q4, Q5);");
    }

    private static GraphStats written(WrittenHookStats writtenHooks) {
        return new GraphStats(0, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, NO_OSM, NO_REASONS, NO_SUGGESTIONS,
                writtenHooks);
    }
}
