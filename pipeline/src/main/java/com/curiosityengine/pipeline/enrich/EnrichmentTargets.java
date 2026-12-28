package com.curiosityengine.pipeline.enrich;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Selects the items {@code build-graph} would curate: every current place, plus every staged topic
 * linked from a current place that is not itself a current place. Which links count is decided in one
 * view, {@code staging.current_topic_link}, that {@code GraphBuilder.insertTopics} reads too. Of those,
 * only items with a Wikipedia title or image file are targets. Each QID appears once, ordered by QID.
 */
@Component
public class EnrichmentTargets {

    private final JdbcClient jdbc;

    public EnrichmentTargets(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Items with a {@code wikipedia_en_title}, keyed by that title. */
    public List<Target> wikipedia() {
        return select("wikipedia_en_title");
    }

    /** Items with an {@code image_file}, keyed by that file name. */
    public List<Target> images() {
        return select("image_file");
    }

    /** Current places with a {@code wikipedia_en_title}: those whose full article may be needed. No topics. */
    public List<PlaceArticle> placeArticles() {
        return jdbc.sql("""
                select qid, wikipedia_en_title, instance_of from staging.place
                where retired_at is null and wikipedia_en_title is not null
                order by qid
                """)
                .query((rs, n) -> new PlaceArticle(rs.getString("qid"), rs.getString("wikipedia_en_title"),
                        List.of((String[]) rs.getArray("instance_of").getArray())))
                .list();
    }

    // column is one of two internal constants, never user input
    private List<Target> select(String column) {
        return jdbc.sql("""
                select qid, %1$s as key from staging.place
                where retired_at is null and %1$s is not null
                union all
                select t.qid, t.%1$s from staging.topic t
                where t.%1$s is not null
                  and t.qid in (select dst_qid from staging.current_topic_link)
                  and not exists (select 1 from staging.place p
                                  where p.qid = t.qid and p.retired_at is null)
                order by qid
                """.formatted(column))
                .query((rs, n) -> new Target(rs.getString("qid"), rs.getString("key")))
                .list();
    }
}
