package com.curiosityengine.pipeline.osm;

import java.util.List;
import java.util.stream.Gatherers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores what a run found to disagree between OpenStreetMap and Wikidata ({@code ops.osm_finding}). */
@Repository
class OsmFindingRepository {

    private static final int BATCH_SIZE = 500;

    private final JdbcClient jdbc;

    OsmFindingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void saveAll(long runId, List<OsmFinding> findings) {
        findings.stream().gather(Gatherers.windowFixed(BATCH_SIZE)).forEach(batch -> save(runId, batch));
    }

    private void save(long runId, List<OsmFinding> findings) {
        jdbc.sql("""
                insert into ops.osm_finding (run_id, qid, feature_id, kind, detail)
                select :runId, f.qid, f.feature_id, f.kind, f.detail
                from unnest(cast(:qids as text[]), cast(:featureIds as text[]), cast(:kinds as text[]),
                            cast(:details as text[])) as f(qid, feature_id, kind, detail)""")
                .param("runId", runId)
                .param("qids", findings.stream().map(f -> f.key().qid()).toArray(String[]::new))
                .param("featureIds", findings.stream().map(f -> f.key().featureId()).toArray(String[]::new))
                .param("kinds", findings.stream().map(f -> f.kind().dbValue()).toArray(String[]::new))
                .param("details", findings.stream().map(OsmFinding::detail).toArray(String[]::new))
                .update();
    }
}
