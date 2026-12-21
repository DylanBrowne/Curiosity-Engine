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
}
