package com.curiosityengine.pipeline.staging;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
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
        topics.upsert(new StagedTopic(QID, "Style", "en", null, List.of("Q1"), null), runId);
        long secondRun = runs.start("test", "topic-test-region");

        // null -> value must count as a change (is distinct from, not <>)
        assertThat(topics.upsert(new StagedTopic(QID, "Style", "en", "a style", List.of("Q1"), null), secondRun)).isTrue();

        var row = jdbc.sql("select description, source_run_id from staging.topic where qid = :q").param("q", QID)
                .query().singleRow();
        assertThat(row).containsEntry("description", "a style").containsEntry("source_run_id", secondRun);
    }

    @Test
    void deleteRemovesTopic() {
        topics.upsert(topic("Gone"), runId);

        assertThat(topics.delete(QID)).isTrue();
        assertThat(topics.delete(QID)).isFalse();
    }

    private static StagedTopic topic(String label) {
        return new StagedTopic(QID, label, "en", "a person", List.of("Q5"), "Wiki Title");
    }
}
