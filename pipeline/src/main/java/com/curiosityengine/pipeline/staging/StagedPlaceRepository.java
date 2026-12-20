package com.curiosityengine.pipeline.staging;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes cleaned places ({@code staging.place}) and rejection records ({@code ops.rejected_record}). */
@Repository
public class StagedPlaceRepository {

    private final JdbcClient jdbc;

    public StagedPlaceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the place, or updates it if any data column changed.
     *
     * <p>The {@code where ... is distinct from ...} clause skips no-op updates, so an unchanged place
     * keeps its original {@code source_run_id} and {@code updated_at}, and the return value counts
     * only real changes. {@code is distinct from} treats two nulls as equal, unlike {@code <>}.
     *
     * @return true if the row was inserted or actually changed
     */
    public boolean upsert(StagedPlace p, String regionCode, long runId) {
        int changed = jdbc.sql("""
                insert into staging.place (qid, region_code, label, label_lang, description, latitude, longitude,
                                           instance_of, wikipedia_en_title, osm_relation_id, source_run_id, updated_at)
                values (:qid, :region, :label, :labelLang, :description, :lat, :lon,
                        :instanceOf, :wiki, :osm, :runId, now())
                on conflict (qid) do update set
                    region_code = excluded.region_code, label = excluded.label, label_lang = excluded.label_lang,
                    description = excluded.description, latitude = excluded.latitude, longitude = excluded.longitude,
                    instance_of = excluded.instance_of, wikipedia_en_title = excluded.wikipedia_en_title,
                    osm_relation_id = excluded.osm_relation_id, source_run_id = excluded.source_run_id,
                    updated_at = now()
                where (place.region_code, place.label, place.label_lang, place.description, place.latitude,
                       place.longitude, place.instance_of, place.wikipedia_en_title, place.osm_relation_id)
                      is distinct from
                      (excluded.region_code, excluded.label, excluded.label_lang, excluded.description,
                       excluded.latitude, excluded.longitude, excluded.instance_of, excluded.wikipedia_en_title,
                       excluded.osm_relation_id)""")
                .param("qid", p.qid())
                .param("region", regionCode)
                .param("label", p.label())
                .param("labelLang", p.labelLang())
                .param("description", p.description())
                .param("lat", p.latitude())
                .param("lon", p.longitude())
                .param("instanceOf", p.instanceOf().toArray(String[]::new))
                .param("wiki", p.wikipediaEnTitle())
                .param("osm", p.osmRelationId())
                .param("runId", runId)
                .update();
        return changed == 1;
    }

    /** Records why an entity was rejected in this run; recording the same rejection twice is a no-op. */
    public void recordRejection(long runId, String qid, String reason) {
        jdbc.sql("""
                insert into ops.rejected_record (run_id, qid, reason) values (:runId, :qid, :reason)
                on conflict (run_id, qid) do nothing""")
                .param("runId", runId)
                .param("qid", qid)
                .param("reason", reason)
                .update();
    }
}
