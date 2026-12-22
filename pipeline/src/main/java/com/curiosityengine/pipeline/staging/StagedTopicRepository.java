package com.curiosityengine.pipeline.staging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes cleaned topics ({@code staging.topic}). */
@Repository
public class StagedTopicRepository {

    private final JdbcClient jdbc;

    public StagedTopicRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the topic, or updates it if any data column changed. Same no-op rule as
     * {@link StagedPlaceRepository#upsert}: an unchanged topic keeps its {@code source_run_id} and
     * {@code updated_at}, and the return value counts only real changes.
     *
     * @return true if the topic was inserted or actually changed
     */
    public boolean upsert(StagedTopic t, long runId) {
        return jdbc.sql("""
                insert into staging.topic (qid, label, label_lang, description, instance_of, wikipedia_en_title,
                                           image_file, source_run_id, updated_at)
                values (:qid, :label, :labelLang, :description, :instanceOf, :wiki, :image, :runId, now())
                on conflict (qid) do update set
                    label = excluded.label, label_lang = excluded.label_lang, description = excluded.description,
                    instance_of = excluded.instance_of, wikipedia_en_title = excluded.wikipedia_en_title,
                    image_file = excluded.image_file, source_run_id = excluded.source_run_id, updated_at = now()
                where (topic.label, topic.label_lang, topic.description, topic.instance_of, topic.wikipedia_en_title,
                       topic.image_file)
                      is distinct from
                      (excluded.label, excluded.label_lang, excluded.description, excluded.instance_of,
                       excluded.wikipedia_en_title, excluded.image_file)""")
                .param("qid", t.qid())
                .param("label", t.label())
                .param("labelLang", t.labelLang())
                .param("description", t.description())
                .param("instanceOf", t.instanceOf().toArray(String[]::new))
                .param("wiki", t.wikipediaEnTitle())
                .param("image", t.imageFile())
                .param("runId", runId)
                .update() == 1;
    }

    /** Removes the topic. Returns whether it existed. */
    public boolean delete(String qid) {
        return jdbc.sql("delete from staging.topic where qid = :qid").param("qid", qid).update() == 1;
    }
}
