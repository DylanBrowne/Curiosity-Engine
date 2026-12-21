package com.curiosityengine.pipeline.graph;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores check results in {@code ops.quality_check_result}. */
@Repository
public class QualityCheckRepository {

    private final JdbcClient jdbc;

    public QualityCheckRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Writes every result for the run; call it outside the build transaction. */
    public void saveAll(long runId, List<QualityCheckResult> results) {
        for (QualityCheckResult r : results) {
            jdbc.sql("""
                    insert into ops.quality_check_result (run_id, check_name, severity, passed, detail)
                    values (:run, :name, :severity, :passed, :detail)""")
                    .param("run", runId)
                    .param("name", r.name())
                    .param("severity", r.severity().name())
                    .param("passed", r.passed())
                    .param("detail", r.detail())
                    .update();
        }
    }
}
