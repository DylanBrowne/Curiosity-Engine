package com.curiosityengine.pipeline.staging;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedTopicRepositoryIT extends PostgresTestBase {

    // Own QID so these tests never collide with other ITs sharing the database.
    private static final String QID = "Q770006001";

    @Autowired StagedTopicRepository topics;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", "topic-test-region");
        topics.delete(QID);
    }

    @Test
    void upsertIsNoOpWhenUnchanged() {
        assertThat(topics.upsert(topic("Architect"), runId)).isTrue();
        long secondRun = runs.start("test", "topic-test-region");

        assertThat(topics.upsert(topic("Architect"), secondRun)).isFalse();

        assertThat(jdbc.sql("select source_run_id from staging.topic where qid = :q").param("q", QID)
                .query(Long.class).single()).isEqualTo(runId);
    }

    @Test
    void upsertUpdatesChangedTopic() {
        topics.upsert(new StagedTopic(QID, "Style", "en", null, List.of("Q1"), null, null, List.of(), 0), runId);
        long secondRun = runs.start("test", "topic-test-region");

        // null -> value must count as a change (is distinct from, not <>)
        StagedTopic described =
                new StagedTopic(QID, "Style", "en", "a style", List.of("Q1"), null, null, List.of(), 0);
        assertThat(topics.upsert(described, secondRun)).isTrue();

        var row = jdbc.sql("select description, source_run_id from staging.topic where qid = :q").param("q", QID)
                .query().singleRow();
        assertThat(row).containsEntry("description", "a style").containsEntry("source_run_id", secondRun);
    }

    @Test
    void upsertDetectsImageFileChange() {
        topics.upsert(topic("Pic"), runId);
        long secondRun = runs.start("test", "topic-test-region");

        assertThat(topics.upsert(withImage(topic("Pic"), "A.jpg"), secondRun)).isTrue();
        assertThat(topics.upsert(withImage(topic("Pic"), "A.jpg"), secondRun)).isFalse();
        assertThat(jdbc.sql("select image_file from staging.topic where qid = :q").param("q", QID)
                .query(String.class).single()).isEqualTo("A.jpg");
    }

    private static StagedTopic withImage(StagedTopic t, String file) {
        return new StagedTopic(t.qid(), t.label(), t.labelLang(), t.description(), t.instanceOf(),
                t.wikipediaEnTitle(), file, t.externalIds(), t.sitelinks());
    }

    @Test
    void changedSitelinksIsAChange() {
        topics.upsert(withSitelinks(topic("Band"), 3), runId);
        long secondRun = runs.start("test", "topic-test-region");

        assertThat(topics.upsert(withSitelinks(topic("Band"), 4), secondRun)).isTrue();
        assertThat(topics.upsert(withSitelinks(topic("Band"), 4), secondRun)).isFalse();
        assertThat(jdbc.sql("select sitelinks from staging.topic where qid = :q").param("q", QID)
                .query(Integer.class).single()).isEqualTo(4);
    }

    private static StagedTopic withSitelinks(StagedTopic t, int sitelinks) {
        return new StagedTopic(t.qid(), t.label(), t.labelLang(), t.description(), t.instanceOf(),
                t.wikipediaEnTitle(), t.imageFile(), t.externalIds(), sitelinks);
    }

    @Test
    void deleteRemovesTopic() {
        topics.upsert(topic("Gone"), runId);

        assertThat(topics.delete(QID)).isTrue();
        assertThat(topics.delete(QID)).isFalse();
    }

    @Test
    void upsertReplacesExternalIds() {
        topics.upsert(withExternalIds("OL1A", "OL2A"), runId);

        // The topic row is unchanged here, so only the IDs can make upsert report a change.
        assertThat(topics.upsert(withExternalIds("OL2A", "OL3W"), runId)).isTrue();
        assertThat(topics.upsert(withExternalIds("OL2A", "OL3W"), runId)).isFalse();

        assertThat(externalIds()).containsExactlyInAnyOrder("OL2A", "OL3W");
    }

    @Test
    void deletingTheItemDeletesItsIds() {
        topics.upsert(withExternalIds("OL1A"), runId);

        topics.delete(QID);

        assertThat(externalIds()).isEmpty();
    }

    private List<String> externalIds() {
        return jdbc.sql("select value from staging.topic_external_id where qid = :q").param("q", QID)
                .query(String.class).list();
    }

    private static StagedTopic withExternalIds(String... values) {
        List<ExternalId> ids = Arrays.stream(values).map(v -> new ExternalId("P648", v)).toList();
        return new StagedTopic(QID, "Author", "en", null, List.of("Q5"), null, null, ids, 0);
    }

    private static StagedTopic topic(String label) {
        return new StagedTopic(QID, label, "en", "a person", List.of("Q5"), "Wiki Title", null, List.of(), 0);
    }
}
