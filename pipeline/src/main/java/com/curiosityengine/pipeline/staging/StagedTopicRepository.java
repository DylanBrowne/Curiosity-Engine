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
     * <p>The topic's external IDs are replaced to match, even when the topic row itself is unchanged.
     *
     * @return true if the topic row or its external IDs were inserted or actually changed
     */
    public boolean upsert(StagedTopic t, long runId) {
        int changed = jdbc.sql("""
                insert into staging.topic (qid, label, label_lang, description, instance_of, wikipedia_en_title,
                                           image_file, sitelinks, source_run_id, updated_at)
                values (:qid, :label, :labelLang, :description, :instanceOf, :wiki, :image, :sitelinks, :runId,
                        now())
                on conflict (qid) do update set
                    label = excluded.label, label_lang = excluded.label_lang, description = excluded.description,
                    instance_of = excluded.instance_of, wikipedia_en_title = excluded.wikipedia_en_title,
                    image_file = excluded.image_file, sitelinks = excluded.sitelinks,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (topic.label, topic.label_lang, topic.description, topic.instance_of, topic.wikipedia_en_title,
                       topic.image_file, topic.sitelinks)
                      is distinct from
                      (excluded.label, excluded.label_lang, excluded.description, excluded.instance_of,
                       excluded.wikipedia_en_title, excluded.image_file, excluded.sitelinks)""")
                .param("qid", t.qid())
                .param("label", t.label())
                .param("labelLang", t.labelLang())
                .param("description", t.description())
                .param("instanceOf", t.instanceOf().toArray(String[]::new))
                .param("wiki", t.wikipediaEnTitle())
                .param("image", t.imageFile())
                .param("sitelinks", t.sitelinks())
                .param("runId", runId)
                .update();
        boolean idsChanged = replaceExternalIds(t);
        return changed == 1 || idsChanged;
    }

    /** Removes the topic and, through the foreign key's cascade, its external IDs. Returns whether it existed. */
    public boolean delete(String qid) {
        return jdbc.sql("delete from staging.topic where qid = :qid").param("qid", qid).update() == 1;
    }

    private boolean replaceExternalIds(StagedTopic t) {
        String[] properties = t.externalIds().stream().map(ExternalId::property).toArray(String[]::new);
        String[] values = t.externalIds().stream().map(ExternalId::value).toArray(String[]::new);
        int deleted = jdbc.sql("""
                delete from staging.topic_external_id
                where qid = :qid
                  and (property, value) not in (select * from unnest(cast(:props as text[]), cast(:vals as text[])))""")
                .param("qid", t.qid())
                .param("props", properties)
                .param("vals", values)
                .update();
        int inserted = jdbc.sql("""
                insert into staging.topic_external_id (qid, property, value)
                select :qid, i.property, i.value
                from unnest(cast(:props as text[]), cast(:vals as text[])) as i(property, value)
                on conflict do nothing""")
                .param("qid", t.qid())
                .param("props", properties)
                .param("vals", values)
                .update();
        return deleted + inserted > 0;
    }
}
