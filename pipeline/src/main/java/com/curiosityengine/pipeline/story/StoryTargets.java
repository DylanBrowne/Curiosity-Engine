package com.curiosityengine.pipeline.story;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads the places that may have a history hook. */
@Repository
class StoryTargets {

    private final JdbcClient jdbc;
    private final StoryProperties props;

    StoryTargets(JdbcClient jdbc, StoryProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    /**
     * The current places of every region that have a staged Wikipedia summary with at least one sentence, ordered by
     * QID. A place is left out if it has types and all of them are on the not-a-destination list: one other type, such
     * as zoo beside nonprofit organization, keeps it.
     */
    List<StoryTarget> all() {
        return jdbc.sql("""
                select p.qid, p.label, p.description, s.revision_id, s.source_url, s.extract
                from staging.place p
                join staging.wikipedia_summary s on s.qid = p.qid
                where p.retired_at is null
                  and (cardinality(p.instance_of) = 0 or not p.instance_of <@ cast(:excluded as text[]))
                order by p.qid""")
                .param("excluded", props.notADestination().toArray(String[]::new))
                .query((rs, n) -> new StoryTarget(rs.getString("qid"), rs.getString("label"),
                        rs.getString("description"), rs.getLong("revision_id"), rs.getString("source_url"),
                        SentenceSplitter.split(rs.getString("extract"))))
                .list().stream()
                .filter(target -> !target.sentences().isEmpty())
                .toList();
    }
}
