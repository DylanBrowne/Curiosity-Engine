package com.curiosityengine.pipeline.staging;

import java.util.Collection;
import java.util.SortedSet;
import java.util.TreeSet;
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
     * <p>The place's links, OSM claims and external IDs are replaced to match: those not in the new set are
     * deleted, new ones inserted. They are written even when the place row itself is unchanged, so a crash
     * between the writes heals on the next run.
     *
     * @return true if the place row, its links, its OSM claims or its external IDs were inserted or actually
     *         changed
     */
    public boolean upsert(StagedPlace p, String regionCode, long runId) {
        int changed = jdbc.sql("""
                insert into staging.place (qid, region_code, label, label_lang, description, latitude, longitude,
                                           instance_of, wikipedia_en_title, image_file,
                                           source_run_id, updated_at)
                values (:qid, :region, :label, :labelLang, :description, :lat, :lon,
                        :instanceOf, :wiki, :image, :runId, now())
                on conflict (qid) do update set
                    region_code = excluded.region_code, label = excluded.label, label_lang = excluded.label_lang,
                    description = excluded.description, latitude = excluded.latitude, longitude = excluded.longitude,
                    instance_of = excluded.instance_of, wikipedia_en_title = excluded.wikipedia_en_title,
                    image_file = excluded.image_file,
                    source_run_id = excluded.source_run_id,
                    updated_at = now()
                where (place.region_code, place.label, place.label_lang, place.description, place.latitude,
                       place.longitude, place.instance_of, place.wikipedia_en_title, place.image_file)
                      is distinct from
                      (excluded.region_code, excluded.label, excluded.label_lang, excluded.description,
                       excluded.latitude, excluded.longitude, excluded.instance_of, excluded.wikipedia_en_title,
                       excluded.image_file)""")
                .param("qid", p.qid())
                .param("region", regionCode)
                .param("label", p.label())
                .param("labelLang", p.labelLang())
                .param("description", p.description())
                .param("lat", p.latitude())
                .param("lon", p.longitude())
                .param("instanceOf", p.instanceOf().toArray(String[]::new))
                .param("wiki", p.wikipediaEnTitle())
                .param("image", p.imageFile())
                .param("runId", runId)
                .update();
        boolean linksChanged = replaceLinks(p);
        boolean claimsChanged = replaceOsmClaims(p);
        boolean idsChanged = replaceExternalIds(p);
        return changed == 1 || linksChanged || claimsChanged || idsChanged;
    }

    /**
     * Removes the place and, through the foreign keys' cascade, its links, OSM claims and external IDs.
     * Returns whether it existed.
     */
    public boolean delete(String qid) {
        return jdbc.sql("delete from staging.place where qid = :qid").param("qid", qid).update() == 1;
    }

    /**
     * Marks the given places as seen in this run and makes them current again. Only existing rows are
     * touched, so QIDs that were rejected or deleted stay absent.
     *
     * @return how many rows were updated
     */
    public int markSeen(Collection<String> qids, long runId) {
        if (qids.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                update staging.place set last_seen_run_id = :runId, retired_at = null
                where qid = any(cast(:qids as text[]))""")
                .param("runId", runId)
                .param("qids", qids.toArray(String[]::new))
                .update();
    }

    /**
     * Retires the region's current places that this run did not see. Call only after the run has
     * otherwise succeeded: a run that stopped early has not seen everything.
     *
     * @return how many places were retired
     */
    public int retireUnseen(String regionCode, long runId) {
        return jdbc.sql("""
                update staging.place set retired_at = now()
                where region_code = :region and last_seen_run_id is distinct from :runId and retired_at is null""")
                .param("region", regionCode)
                .param("runId", runId)
                .update();
    }

    /**
     * The items this run's places link to that are not places themselves: distinct link targets of
     * the region's places seen in the run, minus any QID that stays a current place after this run:
     * a current place in another region, or one in this region seen in this run. A retired place
     * still counts, and so does a place of this region that this run did not see (it is about to be
     * retired, so it is no longer in the graph as a place).
     */
    public SortedSet<String> neighborTargets(String regionCode, long runId) {
        return new TreeSet<>(jdbc.sql("""
                select distinct l.dst_qid
                from staging.place_link l
                join staging.place p on p.qid = l.src_qid
                where p.region_code = :region and p.last_seen_run_id = :runId
                  and not exists (select 1 from staging.place t
                                  where t.qid = l.dst_qid and t.retired_at is null
                                    and (t.region_code <> :region or t.last_seen_run_id = :runId))""")
                .param("region", regionCode)
                .param("runId", runId)
                .query(String.class)
                .list());
    }

    private boolean replaceLinks(StagedPlace p) {
        String[] properties = p.links().stream().map(PlaceLink::property).toArray(String[]::new);
        String[] targets = p.links().stream().map(PlaceLink::targetQid).toArray(String[]::new);
        int deleted = jdbc.sql("""
                delete from staging.place_link
                where src_qid = :qid
                  and (property, dst_qid) not in
                          (select * from unnest(cast(:props as text[]), cast(:dsts as text[])))""")
                .param("qid", p.qid())
                .param("props", properties)
                .param("dsts", targets)
                .update();
        int inserted = jdbc.sql("""
                insert into staging.place_link (src_qid, property, dst_qid)
                select :qid, l.property, l.dst
                        from unnest(cast(:props as text[]), cast(:dsts as text[])) as l(property, dst)
                on conflict do nothing""")
                .param("qid", p.qid())
                .param("props", properties)
                .param("dsts", targets)
                .update();
        return deleted + inserted > 0;
    }

    private boolean replaceOsmClaims(StagedPlace p) {
        String[] features = p.osmClaims().toArray(String[]::new);
        int deleted = jdbc.sql("""
                delete from staging.place_osm_claim
                where qid = :qid and feature_id <> all(cast(:features as text[]))""")
                .param("qid", p.qid())
                .param("features", features)
                .update();
        int inserted = jdbc.sql("""
                insert into staging.place_osm_claim (qid, feature_id)
                select :qid, f from unnest(cast(:features as text[])) as f
                on conflict do nothing""")
                .param("qid", p.qid())
                .param("features", features)
                .update();
        return deleted + inserted > 0;
    }

    private boolean replaceExternalIds(StagedPlace p) {
        String[] properties = p.externalIds().stream().map(ExternalId::property).toArray(String[]::new);
        String[] values = p.externalIds().stream().map(ExternalId::value).toArray(String[]::new);
        int deleted = jdbc.sql("""
                delete from staging.place_external_id
                where qid = :qid
                  and (property, value) not in (select * from unnest(cast(:props as text[]), cast(:vals as text[])))""")
                .param("qid", p.qid())
                .param("props", properties)
                .param("vals", values)
                .update();
        int inserted = jdbc.sql("""
                insert into staging.place_external_id (qid, property, value)
                select :qid, i.property, i.value
                from unnest(cast(:props as text[]), cast(:vals as text[])) as i(property, value)
                on conflict do nothing""")
                .param("qid", p.qid())
                .param("props", properties)
                .param("vals", values)
                .update();
        return deleted + inserted > 0;
    }

    /**
     * Records why a source rejected an entity in this run; recording the same rejection twice is a no-op.
     * {@code source} is one of the {@link RejectionSource} constants.
     */
    public void recordRejection(long runId, String source, String qid, String reason) {
        jdbc.sql("""
                insert into ops.rejected_record (run_id, source, qid, reason) values (:runId, :source, :qid, :reason)
                on conflict (run_id, source, qid) do nothing""")
                .param("runId", runId)
                .param("source", source)
                .param("qid", qid)
                .param("reason", reason)
                .update();
    }
}
