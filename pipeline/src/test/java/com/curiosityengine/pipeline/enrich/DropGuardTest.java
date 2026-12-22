package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.enrich.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DropGuardTest {

    @ParameterizedTest(name = "current={0} next={1} acceptDrop={2} -> passed={3} ({4})")
    @CsvSource({
            "10, 7, false, false, below 80%",
            "10, 8, false, true,  exactly 80%",
            "10, 9, false, true,  above 80%",
            "0,  0, false, true,  first run",
            "0,  5, false, true,  first run",
            "10, 7, true,  true,  overridden",
            "3,  2, false, false, ceil(2.4) = 3",
    })
    void ruleTable(int current, int next, boolean acceptDrop, boolean passed, String why) {
        QualityCheckResult result = DropGuard.check(new DropCheck("summary_count_drop", current, next), acceptDrop);

        assertThat(result.name()).isEqualTo("summary_count_drop");
        assertThat(result.severity()).isEqualTo(Severity.BLOCKING);
        assertThat(result.passed()).as(why).isEqualTo(passed);
        assertThat(result.detail()).startsWith("current=%d next=%d min=".formatted(current, next));
    }

    @Test
    void detailShowsMinimumAndOverride() {
        assertThat(DropGuard.check(new DropCheck("image_count_drop", 10, 7), true).detail())
                .isEqualTo("current=10 next=7 min=8; overridden by --accept-drop");
        assertThat(DropGuard.check(new DropCheck("image_count_drop", 3, 2), false).detail())
                .isEqualTo("current=3 next=2 min=3");
    }

    @Test
    void overrideIsOnlyMentionedWhenItChangedTheOutcome() {
        assertThat(DropGuard.check(new DropCheck("image_count_drop", 10, 9), true).detail())
                .isEqualTo("current=10 next=9 min=8");
        assertThat(DropGuard.check(new DropCheck("image_count_drop", 0, 0), true).detail())
                .doesNotContain("overridden");
    }

    @Test
    void failsOnlyBelowTheMinimum() {
        assertThat(DropGuard.check(new DropCheck("summary_count_drop", 3900, 3120), false).passed()).isTrue();
        assertThat(DropGuard.check(new DropCheck("summary_count_drop", 3900, 3119), false).passed()).isFalse();
    }

    @Test
    void failureMessageShape() {
        assertThat(DropGuard.failureMessage(List.of(new DropCheck("summary_count_drop", 3900, 1200))))
                .isEqualTo("summary_count_drop: 1200 of 3900 (30%) < 80%");
    }

    @Test
    void failureMessagePercentageIsFlooredSoItNeverReads80() {
        assertThat(DropGuard.failureMessage(List.of(new DropCheck("image_count_drop", 10000, 7999))))
                .isEqualTo("image_count_drop: 7999 of 10000 (79%) < 80%");
    }

    @Test
    void failureMessageJoinsChecks() {
        assertThat(DropGuard.failureMessage(List.of(
                new DropCheck("summary_count_drop", 10, 7),
                new DropCheck("image_count_drop", 4, 1))))
                .isEqualTo("summary_count_drop: 7 of 10 (70%) < 80%; image_count_drop: 1 of 4 (25%) < 80%");
    }
}
