package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The per-source drop guard of {@code enrich} (spec §5, step 6): the rows a run would stage must be
 * at least 80% of the rows staged now, or staging is left untouched. Pure rules, no I/O.
 *
 * <p>The minimum is {@code ceil(0.8 × current)} in integer arithmetic, the same rule as the
 * place-count check of {@code build-graph}, so the 80% boundary is exact. A check passes when
 * nothing is staged yet (the first run). The only override is the {@code --accept-drop} flag of the
 * run; there is deliberately no configuration that disables the guard. When the override is what
 * let a check pass, its detail says so, and the run log keeps that record.
 */
final class DropGuard {

    static final String SUMMARY_COUNT_DROP = "summary_count_drop";
    static final String IMAGE_COUNT_DROP = "image_count_drop";
    static final String OVERRIDDEN = "overridden by --accept-drop";

    /**
     * One source's counts.
     *
     * @param name    the check name, the key in {@code ops.quality_check_result}
     * @param current rows staged now
     * @param next    rows this run would stage
     */
    record DropCheck(String name, int current, int next) {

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
    static QualityCheckResult check(DropCheck c, boolean acceptDrop) {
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
    static String failureMessage(List<DropCheck> failed) {
        return failed.stream()
                .map(c -> String.format(Locale.ROOT, "%s: %d of %d (%d%%) < 80%%", c.name(), c.next(), c.current(),
                        100L * c.next() / c.current())) // floored: 79.99% must not print as 80%
                .collect(Collectors.joining("; "));
    }
}
