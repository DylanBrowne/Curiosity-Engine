package com.curiosityengine.pipeline.staging;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedPlaceRepositoryIT extends PostgresTestBase {

    @Autowired StagedPlaceRepository staged;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;
    String qid;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", "test-region");
        qid = "Q" + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L);
    }

    @Test
    void upsertReportsOnlyRealChanges() {
        StagedPlace place = place(qid, "Space Needle");

        assertThat(staged.upsert(place, "test-region", runId)).isTrue();
        long secondRun = runs.start("test", "test-region");
        assertThat(staged.upsert(place, "test-region", secondRun)).isFalse();
        assertThat(staged.upsert(place(qid, "Space Needle (renamed)"), "test-region", secondRun)).isTrue();

        var row = jdbc.sql("select label, source_run_id from staging.place where qid = :q").param("q", qid)
                .query().singleRow();
        assertThat(row).containsEntry("label", "Space Needle (renamed)").containsEntry("source_run_id", secondRun);
    }

    @Test
    void nullToValueIsAChange() {
        // Guards "is distinct from": with "<>", null <> 'x' is null (not true), so this update would be skipped.
        StagedPlace withoutDescription = new StagedPlace(qid, "Lake", "en", null, 47.6, -122.3, List.of(), null, null, List.of());
        StagedPlace withDescription = new StagedPlace(qid, "Lake", "en", "a lake", 47.6, -122.3, List.of(), null, null, List.of());
        staged.upsert(withoutDescription, "test-region", runId);

        assertThat(staged.upsert(withDescription, "test-region", runId)).isTrue();
        assertThat(jdbc.sql("select description from staging.place where qid = :q").param("q", qid)
                .query(String.class).single()).isEqualTo("a lake");
    }

    @Test
    void unchangedUpsertKeepsOriginalRunId() {
        staged.upsert(place(qid, "Stable"), "test-region", runId);
        long secondRun = runs.start("test", "test-region");

        staged.upsert(place(qid, "Stable"), "test-region", secondRun);

        Long source = jdbc.sql("select source_run_id from staging.place where qid = :q").param("q", qid)
                .query(Long.class).single();
        assertThat(source).isEqualTo(runId);
    }

    @Test
    void storesArraysAndNullables() {
        staged.upsert(new StagedPlace(qid, "宇宙針", "ja", null, 47.6, -122.3, List.of("Q1440300", "Q570116"), null, null, List.of()),
                "test-region", runId);

        var row = jdbc.sql("select label, description, wikipedia_en_title, array_length(instance_of, 1) as n "
                        + "from staging.place where qid = :q")
                .param("q", qid).query().singleRow();
        assertThat(row).containsEntry("label", "宇宙針").containsEntry("n", 2);
        assertThat(row.get("description")).isNull();
        assertThat(row.get("wikipedia_en_title")).isNull();
    }

    @Test
    void recordRejectionIsIdempotentPerRun() {
        staged.recordRejection(runId, qid, "no coordinates");
        staged.recordRejection(runId, qid, "no coordinates");

        Integer n = jdbc.sql("select count(*) from ops.rejected_record where run_id = :r and qid = :q")
                .param("r", runId).param("q", qid).query(Integer.class).single();
        assertThat(n).isEqualTo(1);
    }

    @Test
    void upsertReplacesLinks() {
        staged.upsert(withLinks(qid, "A", "B"), "test-region", runId);

        assertThat(staged.upsert(withLinks(qid, "B", "C"), "test-region", runId)).isTrue();

        assertThat(linkTargets()).containsExactlyInAnyOrder("B", "C");
    }

    @Test
    void upsertWithSameLinksIsNoOp() {
        staged.upsert(withLinks(qid, "A", "B"), "test-region", runId);

        assertThat(staged.upsert(withLinks(qid, "A", "B"), "test-region", runId)).isFalse();
        assertThat(linkTargets()).containsExactlyInAnyOrder("A", "B");
    }

    @Test
    void deleteRemovesPlaceAndLinks() {
        staged.upsert(withLinks(qid, "A"), "test-region", runId);

        assertThat(staged.delete(qid)).isTrue();
        assertThat(staged.delete(qid)).isFalse();

        assertThat(jdbc.sql("select count(*) from staging.place where qid = :q").param("q", qid)
                .query(Integer.class).single()).isZero();
        assertThat(linkTargets()).isEmpty();
    }

    @Test
    void markSeenAndRetireUnseen() {
        String other = qid + "9";
        String region = "retire-" + qid;
        staged.upsert(place(qid, "Kept"), region, runId);
        staged.upsert(place(other, "Gone"), region, runId);
        long run = runs.start("test", region);

        assertThat(staged.markSeen(List.of(qid, "Q404404404"), run)).isEqualTo(1); // unknown QID is ignored
        assertThat(staged.retireUnseen(region, run)).isEqualTo(1);
        assertThat(staged.retireUnseen(region, run)).isZero(); // already retired

        assertThat(retired(qid)).isFalse();
        assertThat(retired(other)).isTrue();

        long next = runs.start("test", region);
        staged.markSeen(List.of(other), next);
        assertThat(retired(other)).isFalse();
        assertThat(staged.markSeen(List.of(), next)).isZero();
    }

    private boolean retired(String q) {
        return jdbc.sql("select retired_at is not null from staging.place where qid = :q").param("q", q)
                .query(Boolean.class).single();
    }

    private List<String> linkTargets() {
        return jdbc.sql("select dst_qid from staging.place_link where src_qid = :q").param("q", qid)
                .query(String.class).list();
    }

    private static StagedPlace withLinks(String qid, String... targets) {
        List<PlaceLink> links = java.util.Arrays.stream(targets).map(t -> new PlaceLink("P84", t)).toList();
        return new StagedPlace(qid, "Linked", "en", null, 47.6, -122.3, List.of(), null, null, links);
    }

    private static StagedPlace place(String qid, String label) {
        return new StagedPlace(qid, label, "en", "observation tower", 47.6204, -122.3491,
                List.of("Q1440300"), "Space Needle", null, List.of());
    }
}
