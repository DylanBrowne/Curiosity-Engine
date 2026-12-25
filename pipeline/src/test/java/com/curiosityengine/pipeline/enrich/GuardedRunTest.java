package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class GuardedRunTest {

    private static final RunCounts COUNTS = new RunCounts(1, 2, 3, 4, 5, 6, 7, 8, 9);
    private static final DropCheck KEPT = new DropCheck("kept", 10, 8);
    private static final DropCheck LOST = new DropCheck("lost", 10, 7);
    private static final DropCheck GONE = new DropCheck("gone", 4, 0);
    private static final QualityCheckResult KEPT_RESULT =
            new QualityCheckResult("kept", Severity.BLOCKING, true, "current=10 next=8 min=8");
    private static final QualityCheckResult LOST_RESULT =
            new QualityCheckResult("lost", Severity.BLOCKING, false, "current=10 next=7 min=8");

    PipelineRunRepository runs = mock(PipelineRunRepository.class);
    QualityCheckRepository qualityChecks = mock(QualityCheckRepository.class);
    GuardedRun run = new GuardedRun(9L, runs, qualityChecks, LoggerFactory.getLogger("a job"));

    @Test
    void savesEveryCheckAndPassesIfAllHold() {
        assertThat(run.passesGuard(List.of(KEPT), false)).isTrue();

        verify(qualityChecks).saveAll(9L, List.of(KEPT_RESULT));
        verifyNoInteractions(runs);
    }

    @Test
    void savesEveryCheckAndRefusesIfOneFails() {
        assertThat(run.passesGuard(List.of(KEPT, LOST), false)).isFalse();

        verify(qualityChecks).saveAll(9L, List.of(KEPT_RESULT, LOST_RESULT));
        verifyNoInteractions(runs);
    }

    @Test
    void acceptDropPassesACheckThatFails() {
        assertThat(run.passesGuard(List.of(LOST), true)).isTrue();

        verify(qualityChecks).saveAll(9L, List.of(new QualityCheckResult("lost", Severity.BLOCKING, true,
                "current=10 next=7 min=8; overridden by --accept-drop")));
    }

    @Test
    void blockedRunIsFailedAndNamesOnlyTheFailedChecksInOrder(CapturedOutput output) {
        run.passesGuard(List.of(LOST, KEPT, GONE), false);

        EnrichResult result = run.blocked(COUNTS);

        String verdict = "lost: 7 of 10 (70%) < 80%; gone: 0 of 4 (0%) < 80%";
        verify(runs).fail(9L, COUNTS, verdict);
        verifyNoMoreInteractions(runs);
        assertThat(result.runId()).isEqualTo(9);
        assertThat(result.written()).isFalse();
        assertThat(result.checks()).extracting(QualityCheckResult::name).containsExactly("lost", "kept", "gone");
        assertThat(result.counts()).isEqualTo(COUNTS);
        assertThat(linesOf(output)).singleElement().asString().contains("ERROR")
                .endsWith("Run 9 stopped by the drop guard, staging left unchanged: " + verdict);
    }

    @Test
    void blockedRunLogsWhatItFound(CapturedOutput output) {
        run.passesGuard(List.of(LOST), false);

        run.blocked(COUNTS, "things: 7");

        assertThat(linesOf(output)).singleElement().asString().endsWith(
                "staging left unchanged: lost: 7 of 10 (70%) < 80%. It found things: 7");
    }

    @Test
    void successIsRecordedWithItsChecks(CapturedOutput output) {
        run.passesGuard(List.of(KEPT), false);

        EnrichResult result = run.succeeded(COUNTS);

        verify(runs).succeed(9L, COUNTS);
        verifyNoMoreInteractions(runs);
        assertThat(result).isEqualTo(new EnrichResult(9L, true, List.of(KEPT_RESULT), COUNTS));
        assertThat(linesOf(output)).singleElement().asString().contains("INFO")
                .endsWith("Run 9 succeeded: " + COUNTS);
    }

    @Test
    void successLogsWhatItDid(CapturedOutput output) {
        run.passesGuard(List.of(KEPT), false);

        run.succeeded(COUNTS, "things: 8");

        assertThat(linesOf(output)).singleElement().asString()
                .endsWith("Run 9 succeeded: " + COUNTS + ". things: 8");
    }

    /** What a job that forgot the guard, or did not listen to it, must run into. */
    @Test
    void successNeedsAPassedGuard() {
        assertThatThrownBy(() -> run.succeeded(COUNTS)).isInstanceOf(IllegalStateException.class)
                .hasMessage("staging was written, but the drop guard was not asked");

        run.passesGuard(List.of(LOST), false);

        assertThatThrownBy(() -> run.succeeded(COUNTS)).isInstanceOf(IllegalStateException.class)
                .hasMessage("staging was written, but the drop guard had stopped the run");
        verifyNoInteractions(runs);
    }

    @Test
    void blockedNeedsAFailedCheck() {
        run.passesGuard(List.of(KEPT), false);

        assertThatThrownBy(() -> run.blocked(COUNTS)).isInstanceOf(IllegalStateException.class)
                .hasMessage("the drop guard has not stopped this run");
        verifyNoInteractions(runs);
    }

    @Test
    void failureIsRecordedAndHandedBack(CapturedOutput output) {
        RuntimeException boom = new IllegalStateException("boom");

        assertThat(run.failed(boom, COUNTS)).isSameAs(boom).hasNoSuppressedExceptions();

        verify(runs).fail(9L, COUNTS, "java.lang.IllegalStateException: boom");
        assertThat(output).contains("ERROR").contains("Run 9 failed after " + COUNTS).contains("boom");
    }

    @Test
    void failureAfterThePassedGuardDoesNotMentionTheGuard() {
        run.passesGuard(List.of(KEPT), false);

        run.failed(new IllegalStateException("boom"), COUNTS);

        verify(runs).fail(9L, COUNTS, "java.lang.IllegalStateException: boom");
    }

    @Test
    void verdictStaysFirstWhenSavingTheChecksFails() {
        RuntimeException databaseDown = new IllegalStateException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> run.passesGuard(List.of(LOST), false)).isSameAs(databaseDown);
        run.failed(databaseDown, COUNTS);

        verify(runs).fail(9L, COUNTS, "lost: 7 of 10 (70%) < 80%; then " + databaseDown);
    }

    /** Both attempts to record fail: the first error is the one to throw, and it carries the second. */
    @Test
    void firstErrorIsKeptWhenRecordingItFails(CapturedOutput output) {
        RuntimeException first = new IllegalStateException("database down");
        RuntimeException second = new IllegalStateException("still down");
        doThrow(first, second).when(runs).fail(anyLong(), any(), anyString());
        run.passesGuard(List.of(LOST), false);

        assertThatThrownBy(() -> run.blocked(COUNTS)).isSameAs(first);
        assertThat(run.failed(first, COUNTS)).isSameAs(first).hasSuppressedException(second);

        assertThat(output).contains("Run 9 failed after " + COUNTS).doesNotContain("stopped by the drop guard");
    }

    /** Only the lines about this run, in case something else in the test process logs. */
    private static List<String> linesOf(CapturedOutput output) {
        return output.getOut().lines().filter(line -> line.contains("Run 9 ")).toList();
    }
}
