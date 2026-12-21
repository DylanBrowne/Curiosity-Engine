package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import com.curiosityengine.pipeline.wikidata.FetchedEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class RawEntityRepositoryIT extends PostgresTestBase {

    @Autowired RawEntityRepository raw;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;
    String qid;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", "test-region");
        qid = "Q" + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L); // unique per test
    }

    @Test
    void insertIfNewIsIdempotent() {
        FetchedEntity entity = entity(qid, "{\"id\":\"" + qid + "\",\"labels\":{}}");

        assertThat(raw.insertIfNew(entity, "test-region", runId)).isTrue();
        assertThat(raw.insertIfNew(entity, "test-region", runId)).isFalse();
        assertThat(rowCount(qid)).isEqualTo(1);
    }

    @Test
    void changedPayloadAddsRow() {
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"v\":1}"), "test-region", runId);
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"v\":2}"), "test-region", runId);

        assertThat(rowCount(qid)).isEqualTo(2);
    }

    @Test
    void latestRevisionsReturnsMaxPerQid() {
        String other = qid + "0"; // a QID with no revision at all
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"lastrevid\":3}"), "test-region", runId);
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"lastrevid\":9}"), "test-region", runId);
        raw.insertIfNew(entity(other, "{\"id\":\"" + other + "\"}"), "test-region", runId);

        assertThat(raw.latestRevisions(List.of(qid, other))).containsOnly(entry(qid, 9L));
    }

    @Test
    void latestPayloadPrefersHighestRevision() {
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"lastrevid\":9}"), "test-region", runId);
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"lastrevid\":3}"), "test-region", runId);
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\"}"), "test-region", runId);

        assertThat(raw.latestPayloads(List.of(qid))).containsOnlyKeys(qid);
        assertThat(raw.latestPayloads(List.of(qid)).get(qid)).contains("\"lastrevid\": 9");
        assertThat(raw.latestPayloads(List.of())).isEmpty();
    }

    @Test
    void latestRevisionsLooksUpByQidAcrossRegions() {
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"lastrevid\":4}"), null, runId);

        assertThat(raw.latestRevisions(List.of(qid))).containsOnly(entry(qid, 4L));
    }

    @Test
    void storesProvenance() {
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\"}"), "test-region", runId);

        var row = jdbc.sql("select source_url, license, run_id, region_code from raw.wikidata_entity where qid = :q")
                .param("q", qid).query().singleRow();
        assertThat(row).containsEntry("source_url", "https://example.test/" + qid)
                .containsEntry("license", "CC0-1.0")
                .containsEntry("run_id", runId)
                .containsEntry("region_code", "test-region");
    }

    @Test
    void nonAsciiSurvivesJsonb() {
        String label = "dᶻidᶻəlal̓ič 宇宙針";
        raw.insertIfNew(entity(qid, "{\"id\":\"" + qid + "\",\"label\":\"" + label + "\"}"), "test-region", runId);

        String stored = jdbc.sql("select payload->>'label' from raw.wikidata_entity where qid = :q")
                .param("q", qid).query(String.class).single();
        assertThat(stored).isEqualTo(label);
    }

    private FetchedEntity entity(String qid, String json) {
        return new FetchedEntity(qid, "https://example.test/" + qid, json, Instant.now());
    }

    private int rowCount(String qid) {
        return jdbc.sql("select count(*) from raw.wikidata_entity where qid = :q").param("q", qid)
                .query(Integer.class).single();
    }
}
