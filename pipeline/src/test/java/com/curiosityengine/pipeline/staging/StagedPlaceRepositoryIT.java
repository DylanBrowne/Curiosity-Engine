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
        StagedPlace withoutDescription = new StagedPlace(qid, "Lake", "en", null, 47.6, -122.3, List.of(), null,
                List.of(), null, List.of(), List.of());
        StagedPlace withDescription = new StagedPlace(qid, "Lake", "en", "a lake", 47.6, -122.3, List.of(), null,
                List.of(), null, List.of(), List.of());
        staged.upsert(withoutDescription, "test-region", runId);

        assertThat(staged.upsert(withDescription, "test-region", runId)).isTrue();
        assertThat(jdbc.sql("select description from staging.place where qid = :q").param("q", qid)
                .query(String.class).single()).isEqualTo("a lake");
    }

    @Test
    void upsertDetectsImageFileChange() {
        StagedPlace base = place(qid, "Pic");
        StagedPlace withImage = new StagedPlace(qid, "Pic", "en", base.description(), base.latitude(), base.longitude(),
                base.instanceOf(), base.wikipediaEnTitle(), base.osmClaims(), "A.jpg", List.of(), List.of());
        staged.upsert(base, "test-region", runId);

        assertThat(staged.upsert(withImage, "test-region", runId)).isTrue();
        assertThat(staged.upsert(withImage, "test-region", runId)).isFalse();
        assertThat(jdbc.sql("select image_file from staging.place where qid = :q").param("q", qid)
                .query(String.class).single()).isEqualTo("A.jpg");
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
        staged.upsert(new StagedPlace(qid, "宇宙針", "ja",
                null, 47.6, -122.3, List.of("Q1440300", "Q570116"), null, List.of(), null, List.of(), List.of()),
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
        staged.recordRejection(runId, RejectionSource.WIKIDATA, qid, "no coordinates");
        staged.recordRejection(runId, RejectionSource.WIKIDATA, qid, "no coordinates");

        Integer n = jdbc.sql("select count(*) from ops.rejected_record where run_id = :r and qid = :q")
                .param("r", runId).param("q", qid).query(Integer.class).single();
        assertThat(n).isEqualTo(1);
    }

    @Test
    void sameQidRejectedBySeveralSourcesInOneRun() {
        staged.recordRejection(runId, RejectionSource.WIKIPEDIA, qid, "wikipedia: page missing");
        staged.recordRejection(runId, RejectionSource.COMMONS, qid, "commons: file missing");
        staged.recordRejection(runId, RejectionSource.WIKIPEDIA, qid, "wikipedia: page missing");

        assertThat(jdbc.sql("select source from ops.rejected_record where run_id = :r and qid = :q order by source")
                .param("r", runId).param("q", qid).query(String.class).list())
                .containsExactly(RejectionSource.COMMONS, RejectionSource.WIKIPEDIA);
    }

    @Test
    void rejectionWithoutSourceDefaultsToWikidata() {
        // Rows written before V12 had no source column; the migration's default marks them as Wikidata's.
        jdbc.sql("insert into ops.rejected_record (run_id, qid, reason) values (:r, :q, 'legacy')")
                .param("r", runId).param("q", qid).update();

        assertThat(jdbc.sql("select source from ops.rejected_record where run_id = :r and qid = :q")
                .param("r", runId).param("q", qid).query(String.class).single())
                .isEqualTo(RejectionSource.WIKIDATA);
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
    void upsertReplacesOsmClaims() {
        staged.upsert(withOsmClaims(qid, "r1", "w2"), "test-region", runId);

        assertThat(staged.upsert(withOsmClaims(qid, "w2", "n3"), "test-region", runId)).isTrue();

        assertThat(osmClaims()).containsExactlyInAnyOrder("w2", "n3");
    }

    @Test
    void upsertWithSameOsmClaimsIsNoOp() {
        staged.upsert(withOsmClaims(qid, "w2", "n3"), "test-region", runId);

        assertThat(staged.upsert(withOsmClaims(qid, "w2", "n3"), "test-region", runId)).isFalse();
        assertThat(osmClaims()).containsExactlyInAnyOrder("w2", "n3");
    }

    @Test
    void deletingAPlaceDeletesItsClaims() {
        staged.upsert(withOsmClaims(qid, "r1"), "test-region", runId);

        staged.delete(qid);

        assertThat(osmClaims()).isEmpty();
    }

    @Test
    void upsertReplacesExternalIds() {
        staged.upsert(withExternalIds(qid, "a", "b"), "test-region", runId);

        assertThat(staged.upsert(withExternalIds(qid, "b", "c"), "test-region", runId)).isTrue();
        assertThat(staged.upsert(withExternalIds(qid, "b", "c"), "test-region", runId)).isFalse();

        assertThat(externalIds()).containsExactlyInAnyOrder("b", "c");
    }

    @Test
    void deletingTheItemDeletesItsIds() {
        staged.upsert(withExternalIds(qid, "a"), "test-region", runId);

        staged.delete(qid);

        assertThat(externalIds()).isEmpty();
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

    @Test
    void retireUnseenLeavesOtherRegionsAlone() {
        String region = "retire-r-" + qid;
        String otherRegion = "retire-o-" + qid;
        String foreign = qid + "8";
        staged.upsert(place(qid, "Here"), region, runId);
        staged.upsert(place(foreign, "Elsewhere"), otherRegion, runId);
        long run = runs.start("test", region);

        staged.markSeen(List.of(qid), run);
        staged.retireUnseen(region, run);

        assertThat(retired(foreign)).isFalse();
        assertThat(jdbc.sql("select last_seen_run_id from staging.place where qid = :q").param("q", qid)
                .query(Long.class).single()).isEqualTo(run);
    }

    @Test
    void neighborTargetsIncludesPlaceAboutToBeRetired() {
        String region = "nt-a-" + qid;
        String source = qid + "1";
        String doomed = qid + "2"; // current in this region but not seen in this run
        staged.upsert(withLinks(source, doomed), region, runId);
        staged.upsert(place(doomed, "Doomed"), region, runId);
        long run = runs.start("test", region);
        staged.markSeen(List.of(source), run);

        assertThat(staged.neighborTargets(region, run)).containsExactly(doomed);
    }

    @Test
    void neighborTargetsOnlyFromPlacesSeenInThisRunInThisRegion() {
        String region = "nt-b-" + qid;
        String otherRegion = "nt-c-" + qid;
        String seenSource = qid + "1";
        String unseenSource = qid + "2";
        String foreignSource = qid + "3";
        String keptPlace = qid + "4"; // current place in another region: not a neighbor
        String seenPlace = qid + "5"; // current place seen in this run: not a neighbor
        staged.upsert(withLinks(seenSource, "Q900001", keptPlace, seenPlace), region, runId);
        staged.upsert(withLinks(unseenSource, "Q900002"), region, runId);
        staged.upsert(withLinks(foreignSource, "Q900003"), otherRegion, runId);
        staged.upsert(place(keptPlace, "Kept"), otherRegion, runId);
        staged.upsert(place(seenPlace, "Seen"), region, runId);
        long run = runs.start("test", region);
        staged.markSeen(List.of(seenSource, seenPlace), run);
        staged.markSeen(List.of(foreignSource), runs.start("test", otherRegion));

        assertThat(staged.neighborTargets(region, run)).containsExactly("Q900001");
    }

    private boolean retired(String q) {
        return jdbc.sql("select retired_at is not null from staging.place where qid = :q").param("q", q)
                .query(Boolean.class).single();
    }

    private List<String> linkTargets() {
        return jdbc.sql("select dst_qid from staging.place_link where src_qid = :q").param("q", qid)
                .query(String.class).list();
    }

    private List<String> osmClaims() {
        return jdbc.sql("select feature_id from staging.place_osm_claim where qid = :q").param("q", qid)
                .query(String.class).list();
    }

    private static StagedPlace withOsmClaims(String qid, String... claims) {
        return new StagedPlace(qid, "Mapped", "en", null, 47.6, -122.3, List.of(),
                null, List.of(claims), null, List.of(),
                List.of());
    }

    private List<String> externalIds() {
        return jdbc.sql("select value from staging.place_external_id where qid = :q").param("q", qid)
                .query(String.class).list();
    }

    private static StagedPlace withExternalIds(String qid, String... values) {
        List<ExternalId> ids = java.util.Arrays.stream(values).map(v -> new ExternalId("P3847", v)).toList();
        return new StagedPlace(qid, "Venue", "en", null, 47.6, -122.3, List.of(), null,
                List.of(), null, List.of(), ids);
    }

    private static StagedPlace withLinks(String qid, String... targets) {
        List<PlaceLink> links = java.util.Arrays.stream(targets).map(t -> new PlaceLink("P84", t)).toList();
        return new StagedPlace(qid, "Linked", "en", null, 47.6, -122.3,
                List.of(), null, List.of(), null, links, List.of());
    }

    private static StagedPlace place(String qid, String label) {
        return new StagedPlace(qid, label, "en", "observation tower", 47.6204, -122.3491,
                List.of("Q1440300"), "Space Needle", List.of(), null, List.of(), List.of());
    }
}
