package com.curiosityengine.pipeline.run;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes the run log ({@code ops.pipeline_runs}). */
@Repository
public class PipelineRunRepository {

    static final int MAX_ERROR_LENGTH = 2000;

    private final JdbcClient jdbc;

    public PipelineRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Records the start of a run and returns its id. */
    public long start(String jobName, String regionCode) {
        return jdbc.sql("""
                insert into ops.pipeline_runs (job_name, region_code, status)
                values (:job, :region, 'RUNNING')
                returning id""")
                .param("job", jobName)
                .param("region", regionCode)
                .query(Long.class)
                .single();
    }

    /** Starts a run that belongs to no region, such as the global graph build. */
    public long start(String jobName) {
        return start(jobName, null);
    }

    /** Finishes a run that keeps no counts; the count columns stay NULL. */
    public void succeed(long runId) {
        finish(runId, RunStatus.SUCCEEDED, null, null);
    }

    /** Marks a run without counts failed; the message is truncated like {@link #fail(long, RunCounts, String)}. */
    public void fail(long runId, String errorMessage) {
        fail(runId, null, errorMessage);
    }

    /** The newest SUCCEEDED run of a job, if any. */
    public OptionalLong latestSucceededId(String jobName) {
        return jdbc.sql("""
                select id from ops.pipeline_runs
                where job_name = :job and status = 'SUCCEEDED'
                order by id desc limit 1""")
                .param("job", jobName)
                .query(Long.class)
                .optional()
                .map(OptionalLong::of)
                .orElseGet(OptionalLong::empty);
    }

    public void succeed(long runId, RunCounts counts) {
        finish(runId, RunStatus.SUCCEEDED, counts, null);
    }

    /** Marks the run failed; the message is truncated to {@value #MAX_ERROR_LENGTH} characters. */
    public void fail(long runId, RunCounts countsSoFar, String errorMessage) {
        String message = errorMessage == null || errorMessage.length() <= MAX_ERROR_LENGTH
                ? errorMessage
                : errorMessage.substring(0, MAX_ERROR_LENGTH);
        finish(runId, RunStatus.FAILED, countsSoFar, message);
    }

    public Optional<PipelineRun> find(long runId) {
        return jdbc.sql("select * from ops.pipeline_runs where id = :id")
                .param("id", runId)
                .query(PipelineRunRepository::mapRow)
                .optional();
    }

    /** A null {@code counts} writes NULL count columns (not zeros), so {@link #find} reports no counts. */
    private void finish(long runId, RunStatus status, RunCounts counts, String errorMessage) {
        int updated = jdbc.sql("""
                update ops.pipeline_runs
                set status = :status, finished_at = now(),
                    discovered = :discovered, fetched = :fetched, raw_inserted = :raw, staged_upserted = :staged,
                    rejected = :rejected, skipped = :skipped, retired = :retired, topics_staged = :topics,
                    enriched = :enriched,
                    error_message = :error
                where id = :id and status = 'RUNNING'""")
                .param("status", status.name())
                .param("discovered", counts == null ? null : counts.discovered())
                .param("fetched", counts == null ? null : counts.fetched())
                .param("raw", counts == null ? null : counts.rawInserted())
                .param("staged", counts == null ? null : counts.stagedUpserted())
                .param("rejected", counts == null ? null : counts.rejected())
                .param("skipped", counts == null ? null : counts.skipped())
                .param("retired", counts == null ? null : counts.retired())
                .param("topics", counts == null ? null : counts.topicsStaged())
                .param("enriched", counts == null ? null : counts.enriched())
                .param("error", errorMessage)
                .param("id", runId)
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Run " + runId + " does not exist or is not RUNNING");
        }
    }

    private static PipelineRun mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp finished = rs.getTimestamp("finished_at");
        Integer raw = (Integer) rs.getObject("raw_inserted");
        RunCounts counts = raw == null
                ? null
                : new RunCounts(rs.getInt("discovered"), rs.getInt("fetched"), raw, rs.getInt("staged_upserted"),
                        rs.getInt("rejected"), rs.getInt("skipped"), rs.getInt("retired"), rs.getInt("topics_staged"),
                        rs.getInt("enriched"));
        return new PipelineRun(
                rs.getLong("id"),
                rs.getString("job_name"),
                rs.getString("region_code"),
                RunStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("started_at").toInstant(),
                finished == null ? null : finished.toInstant(),
                counts,
                rs.getString("error_message"));
    }
}
