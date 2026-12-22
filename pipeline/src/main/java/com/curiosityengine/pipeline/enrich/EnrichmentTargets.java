package com.curiosityengine.pipeline.enrich;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Selects the items {@code build-graph} would curate: every current place, plus every staged topic
 * linked from a current place that is not itself a current place (the rule in
 * {@code GraphBuilder.insertTopics}). Of those, only items with a Wikipedia title or image file are
 * targets. Each QID appears once, ordered by QID.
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

    // column is one of two internal constants, never user input
    private List<Target> select(String column) {
        return jdbc.sql("""
                select qid, %1$s as key from staging.place
                where retired_at is null and %1$s is not null
                union all
                select t.qid, t.%1$s from staging.topic t
                where t.%1$s is not null
                  and t.qid in (select l.dst_qid
                                from staging.place_link l
                                join staging.place p on p.qid = l.src_qid and p.retired_at is null)
                  and not exists (select 1 from staging.place p
                                  where p.qid = t.qid and p.retired_at is null)
                order by qid
                """.formatted(column))
                .query((rs, n) -> new Target(rs.getString("qid"), rs.getString("key")))
                .list();
    }
}
