package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Test helper that writes staging rows and clears the graph-related tables. The build is global
 * and the test database is shared, so graph tests start from nothing with {@link #clearAll}.
 */
public class StagingFixtures {

    private final JdbcClient jdbc;

    public StagingFixtures(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void clearAll() {
        // Curated enrichment first: it references curated.item.
        jdbc.sql("delete from curated.item_summary").update();
        jdbc.sql("delete from curated.item_image").update();
        jdbc.sql("delete from staging.wikipedia_summary").update();
        jdbc.sql("delete from staging.item_image").update();
        jdbc.sql("delete from staging.osm_link").update(); // references staging.osm_feature
        jdbc.sql("delete from staging.osm_feature").update();
        jdbc.sql("delete from staging.osm_extract").update();
        jdbc.sql("delete from curated.edge").update();
        jdbc.sql("delete from curated.item").update();
        jdbc.sql("delete from staging.place_link").update();
        jdbc.sql("delete from staging.place").update();
        jdbc.sql("delete from staging.topic").update();
    }

    public void place(String qid, double lat, double lon, long runId) {
        jdbc.sql("""
                insert into staging.place (qid, region_code, label, label_lang, latitude, longitude,
                                           instance_of, source_run_id)
                values (:q, 'graph-test', :l, 'en', :lat, :lon, array['Q1'], :r)
                """).param("q", qid).param("l", "Label " + qid).param("lat", lat).param("lon", lon)
                .param("r", runId).update();
    }

    public void retire(String qid) {
        jdbc.sql("update staging.place set retired_at = now() where qid = :q").param("q", qid).update();
    }

    public void topic(String qid, long runId) {
        jdbc.sql("""
                insert into staging.topic (qid, label, label_lang, instance_of, source_run_id)
                values (:q, :l, 'en', array['Q2'], :r)
                """).param("q", qid).param("l", "Topic " + qid).param("r", runId).update();
    }

    public void link(String src, String property, String dst) {
        jdbc.sql("insert into staging.place_link (src_qid, property, dst_qid) values (:s, :p, :d)")
                .param("s", src).param("p", property).param("d", dst).update();
    }

    /** Stages Wikidata's claim that {@code featureId}, such as {@code w123}, is the place on OpenStreetMap. */
    public void osmClaim(String qid, String featureId) {
        jdbc.sql("insert into staging.place_osm_claim (qid, feature_id) values (:q, :f)")
                .param("q", qid).param("f", featureId).update();
    }

    /** Sets {@code wikipedia_en_title} on a staged place or topic. */
    public void wikipediaTitle(String qid, String title) {
        jdbc.sql("update staging.place set wikipedia_en_title = :t where qid = :q").param("t", title).param("q", qid).update();
        jdbc.sql("update staging.topic set wikipedia_en_title = :t where qid = :q").param("t", title).param("q", qid).update();
    }

    /** Sets {@code image_file} on a staged place or topic. */
    public void imageFile(String qid, String file) {
        jdbc.sql("update staging.place set image_file = :f where qid = :q").param("f", file).param("q", qid).update();
        jdbc.sql("update staging.topic set image_file = :f where qid = :q").param("f", file).param("q", qid).update();
    }

    /** Stages a Wikipedia summary for {@code qid}; the extract is {@code "Extract " + qid + suffix}. */
    public void summary(String qid, String suffix, long runId) {
        jdbc.sql("""
                insert into staging.wikipedia_summary (qid, title, page_id, revision_id, extract, source_url,
                                                       license, source_run_id)
                values (:q, :t, 1, 42, :e, :u, 'CC-BY-SA-4.0', :r)
                """).param("q", qid).param("t", "Title " + qid).param("e", "Extract " + qid + suffix)
                .param("u", "https://en.wikipedia.org/wiki/Title_" + qid).param("r", runId).update();
    }

    /** Stages a Commons image for {@code qid} with the given license code, attribution required, artist set. */
    public void image(String qid, String licenseCode, long runId) {
        jdbc.sql("""
                insert into staging.item_image (qid, file_name, thumb_url, original_url, description_url,
                                                license_code, license_name, license_url, attribution_required,
                                                artist, credit, source_run_id)
                values (:q, :f, :thumb, :orig, :desc, :code, 'Some license', 'https://example.org/license',
                        true, 'Jane Doe', 'Own work', :r)
                """).param("q", qid).param("f", qid + ".jpg")
                .param("thumb", "https://upload.example.org/thumb/" + qid + ".jpg")
                .param("orig", "https://upload.example.org/" + qid + ".jpg")
                .param("desc", "https://commons.example.org/File:" + qid + ".jpg")
                .param("code", licenseCode).param("r", runId).update();
    }
}
