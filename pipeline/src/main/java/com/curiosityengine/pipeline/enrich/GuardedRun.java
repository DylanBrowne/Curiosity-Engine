package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.graph.DropGuard;
import com.curiosityengine.pipeline.graph.DropGuard.DropCheck;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;

/**
 * One run of a job that stages behind the {@link DropGuard}: it asks the guard, and records how the run ended in
 * {@code ops.pipeline_runs} and in the job's log. The job starts the run and does the work:
 *
 * <pre>{@code
 * long runId = runs.start(JOB_NAME);
 * GuardedRun run = new GuardedRun(runId, runs, qualityChecks, log);
 * try {
 *     // fetch, store in raw, work out what to stage
 *     if (!run.passesGuard(drops, acceptDrop)) {
 *         return run.blocked(counts);
 *     }
 *     // write staging
 *     return run.succeeded(counts);
 * } catch (RuntimeException e) {
 *     throw run.failed(e, counts);
 * }
 * }</pre>
 */
public final class GuardedRun {

    private final long runId;
    private final PipelineRunRepository runs;
    private final QualityCheckRepository qualityChecks;
    private final Logger log;
    private List<QualityCheckResult> checks = List.of();
    private String verdict; // set once the drop guard has stopped the run

    /**
     * @param runId a run that has been started and not ended
     * @param log   the job's own logger, so that its name stays on the lines about its runs
     */
    public GuardedRun(long runId, PipelineRunRepository runs, QualityCheckRepository qualityChecks, Logger log) {
        this.runId = runId;
        this.runs = runs;
        this.qualityChecks = qualityChecks;
        this.log = log;
    }

    /**
     * Runs the drop guard and saves every result in {@code ops.quality_check_result}.
     *
     * @param acceptDrop let the run pass even if a check fails ({@code --accept-drop})
     * @return whether the job may write staging. If not, it must end with {@link #blocked}.
     */
    public boolean passesGuard(List<DropCheck> drops, boolean acceptDrop) {
        List<QualityCheckResult> results = new ArrayList<>();
        List<DropCheck> failed = new ArrayList<>();
        for (DropCheck drop : drops) {
            QualityCheckResult result = DropGuard.check(drop, acceptDrop);
            results.add(result);
            if (!result.passed()) {
                failed.add(drop);
            }
        }
        checks = results;
        // Before saving: if that fails, the verdict still gets into the run log.
        if (!failed.isEmpty()) {
            verdict = DropGuard.failureMessage(failed);
        }
        qualityChecks.saveAll(runId, checks);
        return verdict == null;
    }

    /**
     * Ends a run that the guard stopped: FAILED, with the failed checks as its error message.
     *
     * @throws IllegalStateException if the guard has not stopped it, which is a mistake in the job
     */
    public EnrichResult blocked(RunCounts counts) {
        return blocked(counts, "");
    }

    /** @param summary what the run found, for the log only */
    public EnrichResult blocked(RunCounts counts, String summary) {
        if (verdict == null) {
            throw new IllegalStateException("the drop guard has not stopped this run");
        }
        runs.fail(runId, counts, verdict);
        log.error("Run {} stopped by the drop guard, staging left unchanged: {}{}", runId, verdict,
                summary.isEmpty() ? "" : ". It found " + summary);
        return new EnrichResult(runId, false, checks, counts);
    }

    /**
     * Ends a run that has written staging.
     *
     * @throws IllegalStateException if the guard was not asked or had stopped the run, which is a mistake in the job.
     *                               That is too late for staging, but the run does not pass for a good one.
     */
    public EnrichResult succeeded(RunCounts counts) {
        return succeeded(counts, "");
    }

    /** @param summary what the run did, for the log only */
    public EnrichResult succeeded(RunCounts counts, String summary) {
        if (checks.isEmpty() || verdict != null) {
            throw new IllegalStateException("staging was written, but the drop guard "
                    + (verdict == null ? "was not asked" : "had stopped the run"));
        }
        runs.succeed(runId, counts);
        log.info("Run {} succeeded: {}{}", runId, counts, summary.isEmpty() ? "" : ". " + summary);
        return new EnrichResult(runId, true, checks, counts);
    }

    /**
     * Records what stopped the run. Never throws, so that a failure to record it cannot hide it.
     *
     * @return {@code e}, for the job to throw
     */
    public RuntimeException failed(RuntimeException e, RunCounts countsSoFar) {
        try {
            // If the guard stopped the run, its verdict stays first: recording it is what failed.
            runs.fail(runId, countsSoFar, verdict == null ? e.toString() : verdict + "; then " + e);
        } catch (RuntimeException recordingFailed) {
            // Often the same outage (database down). Keep the real cause on top.
            e.addSuppressed(recordingFailed);
        }
        log.error("Run {} failed after {}", runId, countsSoFar, e);
        return e;
    }
}
