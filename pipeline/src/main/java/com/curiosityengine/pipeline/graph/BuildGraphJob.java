package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rebuilds the curated graph and promotes it only if every blocking quality check passes.
 *
 * <p>The rebuild and the checks run in one {@code REPEATABLE READ} transaction: staging is read as
 * a single snapshot, and readers keep seeing the previous graph until commit. If a blocking check
 * fails the transaction is rolled back, so curated keeps the last good graph. The check results
 * are written <em>afterwards</em>, together with the run's final status, in a second short
 * transaction (so results and status commit or fail as one); writing them inside the build would
 * let the rollback erase the very evidence of why the build was rejected.
 *
 * <p>A build blocked by a check is a normal outcome, returned as a {@link BuildResult} with
 * {@code promoted == false} (the run is FAILED). An unexpected exception (a constraint violation,
 * the database going away) is recorded as FAILED with no results and rethrown. If the graph was
 * already promoted and only the post-build recording fails, the run is still FAILED (its
 * bookkeeping failed) but the message says "graph promoted", so nobody assumes the old graph is live.
 */
@Component
public class BuildGraphJob {

    public static final String JOB_NAME = "build-graph";
    private static final Logger log = LoggerFactory.getLogger(BuildGraphJob.class);

    private final TransactionTemplate tx;
    private final TransactionTemplate recordTx;
    private final JdbcClient jdbc;
    private final GraphBuilder builder;
    private final QualityChecks checks;
    private final QualityCheckRepository checkResults;
    private final PipelineRunRepository runs;

    public BuildGraphJob(PlatformTransactionManager txManager, JdbcClient jdbc, GraphBuilder builder,
            QualityChecks checks, QualityCheckRepository checkResults, PipelineRunRepository runs) {
        this.tx = new TransactionTemplate(txManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.recordTx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
        this.builder = builder;
        this.checks = checks;
        this.checkResults = checkResults;
        this.runs = runs;
    }

    /**
     * @param acceptDrop let the build pass the place-count-drop and suggestion-count-drop checks (an intentional
     *                   shrink)
     * @throws RuntimeException whatever stopped the build, after it has been recorded as FAILED
     */
    public BuildResult run(boolean acceptDrop) {
        long runId = runs.start(JOB_NAME);
        boolean promoted = false;
        try {
            // Informational only (recorded in the summary); deliberately read outside the snapshot.
            Long latestIngest = latestIngestRunId();
            AtomicReference<List<QualityCheckResult>> results = new AtomicReference<>();
            tx.executeWithoutResult(status -> {
                Baseline baseline = baseline();
                GraphStats stats = builder.rebuild(runId);
                List<QualityCheckResult> found = checks.run(stats, baseline, acceptDrop, latestIngest);
                results.set(found);
                if (blockingFailures(found).findAny().isPresent()) {
                    status.setRollbackOnly();
                }
            });
            List<QualityCheckResult> found = results.get();
            String blockedBy = blockingFailures(found).map(QualityCheckResult::name)
                    .collect(Collectors.joining(", "));
            promoted = blockedBy.isEmpty(); // the build transaction has committed
            recordTx.executeWithoutResult(status -> {
                checkResults.saveAll(runId, found);
                if (blockedBy.isEmpty()) {
                    runs.succeed(runId);
                } else {
                    runs.fail(runId, "blocked by: " + blockedBy);
                }
            });
            if (promoted) {
                log.info("Run {}: graph promoted", runId);
                return new BuildResult(runId, true, found);
            }
            log.error("Run {}: graph NOT promoted, blocked by: {}", runId, blockedBy);
            return new BuildResult(runId, false, found);
        } catch (RuntimeException e) {
            try {
                runs.fail(runId, promoted
                        ? "graph promoted; recording results failed: " + e
                        : e.toString());
            } catch (RuntimeException recordingFailed) {
                e.addSuppressed(recordingFailed); // keep the real cause on top
            }
            log.error("Run {} failed{}", runId, promoted ? " (graph was promoted)" : "", e);
            throw e;
        }
    }

    /** The counts of the graph that is about to be replaced. */
    private Baseline baseline() {
        return new Baseline(count("select count(*) from curated.item where kind = 'place'"),
                count("select count(*) from curated.suggestion"));
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    private Long latestIngestRunId() {
        OptionalLong id = runs.latestSucceededId(IngestRegionJob.JOB_NAME);
        return id.isPresent() ? id.getAsLong() : null;
    }

    private static Stream<QualityCheckResult> blockingFailures(List<QualityCheckResult> results) {
        return results.stream().filter(r -> r.severity() == Severity.BLOCKING && !r.passed());
    }
}
