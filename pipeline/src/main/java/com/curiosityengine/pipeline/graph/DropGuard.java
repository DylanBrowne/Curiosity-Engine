package com.curiosityengine.pipeline.graph;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The drop guard of {@code enrich-music}, {@code enrich-books}, {@code enrich} and {@code enrich-osm}:
 * what a run would stage must be at least 80% of what is staged now, or staging is left untouched.
 * {@code enrich-music} counts the region's places with a music moment, {@code enrich-books} its places and their linked
 * topics with a book, {@code enrich} the rows of each source, {@code enrich-osm}
 * the region's places with a shown OpenStreetMap link. The full articles of {@code enrich} are compared with those it
 * needs and not with those staged now, because fewer are needed whenever somebody finds that a place is no destination.
 * Pure rules, no I/O.
 *
 * <p>The minimum is {@code ceil(0.8 × current)} in integer arithmetic, the same rule as the
 * place-count and suggestion-count checks of {@code build-graph}, so the 80% boundary is exact. A check passes when
 * nothing is staged yet (the first run), and the one for full articles when none is needed. The only override is the
 * {@code --accept-drop} flag of the run; there is deliberately no configuration that disables the guard. When the
 * override is what let a check pass, its detail says so, and the run log keeps that record.
 */
public final class DropGuard {

    public static final String SUMMARY_COUNT_DROP = "summary_count_drop";
    public static final String IMAGE_COUNT_DROP = "image_count_drop";
    public static final String ARTICLE_COUNT_DROP = "article_count_drop";
    public static final String OSM_LINK_COUNT_DROP = "osm_link_count_drop";
    public static final String MUSIC_PLACE_COUNT_DROP = "music_place_count_drop";
    public static final String BOOK_ITEM_COUNT_DROP = "book_item_count_drop";
    static final String OVERRIDDEN = "overridden by --accept-drop";

    /**
     * The two counts that one check compares.
     *
     * @param name    the check name, the key in {@code ops.quality_check_result}
     * @param current how many are staged now, or for {@link #ARTICLE_COUNT_DROP} how many this run needs
     * @param next    how many this run would stage
     */
    public record DropCheck(String name, int current, int next) {

        int min() {
            return (current * 4 + 4) / 5; // ceil(0.8 * current)
        }

        /** The rule itself, without the override. */
        boolean holds() {
            return current == 0 || next >= min();
        }
    }

    private DropGuard() {
    }

    /** Evaluates one check. The detail mentions the override only when it changed the outcome. */
    public static QualityCheckResult check(DropCheck c, boolean acceptDrop) {
        String detail = String.format(Locale.ROOT, "current=%d next=%d min=%d", c.current(), c.next(), c.min());
        boolean overridden = acceptDrop && !c.holds();
        if (overridden) {
            detail += "; " + OVERRIDDEN;
        }
        return new QualityCheckResult(c.name(), Severity.BLOCKING, c.holds() || acceptDrop, detail);
    }

    /**
     * The run's error message, for example {@code summary_count_drop: 1200 of 3900 (30%) < 80%}. The
     * percentage is floored, so a failing check never reads {@code (80%) < 80%}.
     */
    public static String failureMessage(List<DropCheck> failed) {
        return failed.stream()
                .map(c -> String.format(Locale.ROOT, "%s: %d of %d (%d%%) < 80%%", c.name(), c.next(), c.current(),
                        100L * c.next() / c.current())) // floored: 79.99% must not print as 80%
                .collect(Collectors.joining("; "));
    }
}
