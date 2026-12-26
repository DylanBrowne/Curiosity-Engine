package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Fills {@code curated.suggestion} with the places that pass the {@link SuggestionRules}. Unlike the other steps of the
 * build, it reads the places into Java, where the rules are.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: every step runs in that of the build.
 */
@Component
class SuggestionBuilder {

    private final JdbcClient jdbc;
    private final SuggestionRules rules;

    SuggestionBuilder(JdbcClient jdbc, SuggestionRules rules) {
        this.jdbc = jdbc;
        this.rules = rules;
    }

    /** Empties the table. Call it before the items are deleted, because the rows reference them. */
    void clear() {
        jdbc.sql("delete from curated.suggestion").update();
    }

    /** Fills the empty table. Call it after the items, summaries, images and music are in the graph. */
    SuggestionStats rebuild() {
        List<String> suggested = new ArrayList<>();
        SortedMap<DroppedBy, Integer> dropped = new TreeMap<>();
        for (SuggestionRules.Candidate place : candidates()) {
            Optional<DroppedBy> rule = rules.droppedBy(place);
            if (rule.isPresent()) {
                dropped.merge(rule.get(), 1, Integer::sum);
            } else {
                suggested.add(place.qid());
            }
        }
        insert(suggested);
        return new SuggestionStats(suggested.size(), dropped);
    }

    /** The curated places. Only their types come from staging, because the graph does not keep them. */
    private List<SuggestionRules.Candidate> candidates() {
        return jdbc.sql("""
                select i.qid, p.instance_of, s.extract,
                       exists (select 1 from curated.item_image m where m.qid = i.qid) as has_image,
                       exists (select 1 from curated.music_moment m where m.qid = i.qid) as has_moment,
                       exists (select 1 from curated.venue_end e where e.qid = i.qid) as has_end
                from curated.item i
                join staging.place p on p.qid = i.qid
                left join curated.item_summary s on s.qid = i.qid
                where i.kind = 'place'
                """).query((rs, n) -> new SuggestionRules.Candidate(rs.getString("qid"),
                        List.of((String[]) rs.getArray("instance_of").getArray()), rs.getString("extract"),
                        rs.getBoolean("has_image"), rs.getBoolean("has_moment"), rs.getBoolean("has_end")))
                .list();
    }

    private void insert(List<String> qids) {
        jdbc.sql("insert into curated.suggestion (qid) select qid from unnest(cast(:qids as text[])) as s(qid)")
                .param("qids", qids.toArray(String[]::new))
                .update();
    }
}
