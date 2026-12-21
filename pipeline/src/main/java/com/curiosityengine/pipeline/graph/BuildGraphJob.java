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
 * are written <em>afterwards</em> in separate statements, otherwise the rollback would erase the
 * very evidence of why the build was rejected.
 *
 * <p>A build blocked by a check is a normal outcome, returned as a {@link BuildResult} with
 * {@code promoted == false} (the run is FAILED). An unexpected exception (a constraint violation,
 * the database going away) is recorded as FAILED with no results and rethrown.
 */
@Component
public class BuildGraphJob {

    public static final String JOB_NAME = "build-graph";
    private static final Logger log = LoggerFactory.getLogger(BuildGraphJob.class);

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final GraphBuilder builder;
    private final QualityChecks checks;
    private final QualityCheckRepository checkResults;
    private final PipelineRunRepository runs;

    public BuildGraphJob(PlatformTransactionManager txManager, JdbcClient jdbc, GraphBuilder builder,
            QualityChecks checks, QualityCheckRepository checkResults, PipelineRunRepository runs) {
        this.tx = new TransactionTemplate(txManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.jdbc = jdbc;
        this.builder = builder;
        this.checks = checks;
        this.checkResults = checkResults;
        this.runs = runs;
    }

    /**
     * @param acceptDrop let the build pass the place-count-drop check (an intentional shrink)
     * @throws RuntimeException whatever stopped the build, after it has been recorded as FAILED
     */
    public BuildResult run(boolean acceptDrop) {
        long runId = runs.start(JOB_NAME);
        try {
            Long latestIngest = latestIngestRunId();
            AtomicReference<List<QualityCheckResult>> results = new AtomicReference<>();
            tx.executeWithoutResult(status -> {
                int baseline = jdbc.sql("select count(*) from curated.item where kind = 'place'")
                        .query(Integer.class).single();
                GraphStats stats = builder.rebuild(runId);
                List<QualityCheckResult> found = checks.run(stats, baseline, acceptDrop, latestIngest);
                results.set(found);
                if (blockingFailures(found).findAny().isPresent()) {
                    status.setRollbackOnly();
                }
            });
            List<QualityCheckResult> found = results.get();
            checkResults.saveAll(runId, found);
            String blockedBy = blockingFailures(found).map(QualityCheckResult::name)
                    .collect(Collectors.joining(", "));
            if (blockedBy.isEmpty()) {
                runs.succeed(runId);
                log.info("Run {}: graph promoted", runId);
                return new BuildResult(runId, true, found);
            }
            runs.fail(runId, "blocked by: " + blockedBy);
            log.error("Run {}: graph NOT promoted, blocked by: {}", runId, blockedBy);
            return new BuildResult(runId, false, found);
        } catch (RuntimeException e) {
            try {
                runs.fail(runId, e.toString());
            } catch (RuntimeException recordingFailed) {
                e.addSuppressed(recordingFailed); // keep the real cause on top
            }
            log.error("Run {} failed", runId, e);
            throw e;
        }
    }

    private Long latestIngestRunId() {
        OptionalLong id = runs.latestSucceededId(IngestRegionJob.JOB_NAME);
        return id.isPresent() ? id.getAsLong() : null;
    }

    private static Stream<QualityCheckResult> blockingFailures(List<QualityCheckResult> results) {
        return results.stream().filter(r -> r.severity() == Severity.BLOCKING && !r.passed());
    }
}
