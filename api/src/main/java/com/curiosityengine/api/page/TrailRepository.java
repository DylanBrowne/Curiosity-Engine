package com.curiosityengine.api.page;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Follows links from an item to places two or three links away, and picks the ways a page offers. */
@Repository
class TrailRepository {

    private final JdbcClient jdbc;

    private final EdgeRepository edges;

    TrailRepository(JdbcClient jdbc, EdgeRepository edges) {
        this.jdbc = jdbc;
        this.edges = edges;
    }

    /** One link of a way: {@code edge} as stored, {@code out} if the item before it states it. */
    private record Step(EdgeRepository.Edge edge, boolean out) {

        String to() {
            return out ? edge.dstQid() : edge.srcQid();
        }
    }

    /** Up to 5 trails from this item, the best first. It takes the same number of queries however many there are. */
    List<Trail> trails(String qid) {
        List<List<Step>> ways = ways(qid);
        List<Step> steps = ways.stream().flatMap(List::stream).toList();
        Map<String, SmallItem> items = edges.smallItems(steps.stream().map(Step::to).distinct().toList())
                .stream()
                .collect(Collectors.toMap(SmallItem::qid, Function.identity()));
        Map<EdgeRepository.Edge, Source> sources = edges.sources(steps.stream().map(Step::edge).toList());
        return ways.stream()
                .map(way -> new Trail(way.stream()
                        .map(step -> new Link(
                                step.edge().relation(),
                                step.out() ? "out" : "in",
                                items.get(step.to()),
                                sources.get(step.edge())))
                        .toList()))
                .toList();
    }

    private List<List<Step>> ways(String qid) {
        // The rules:
        // - Links count in both directions, but nearby only as stored: a place has its own nearest places.
        // - At most one nearby in a way, because two in a row only say "a bit further".
        // - No item twice, so a way never goes back.
        // - No exception after the start, so that no way leads through a private home or the like.
        // - At most 3 links, so the search always ends.
        // - A way ends at a place that can be suggested and is not one link away, which the page shows already.
        // The ranking:
        // - Ways without nearby first, because a real link says more than closeness.
        // - Then the way whose widest item has the fewest links: an architect of 5 buildings says more than a style
        //   of 30. Links of kind nearby are not counted, they say nothing about how special an item is.
        // - Then the shorter way, then the QIDs and relations by code point, so that the order is always the same.
        // - Only the best way to each end, at most 2 ways with the same first item, and 5 in all, for variety.
        // The slices have a space after the colon, or Spring would take what follows for a parameter.
        return jdbc.sql("""
                        with recursive step as (
                          select :qid::text as qid, array[:qid::text] as path, array[]::text[] as how, 0 as depth,
                                 false as near
                          union all
                          select n.next, s.path || n.next, s.how || n.how, s.depth + 1,
                                 s.near or n.edge_type = 'nearby'
                          from step s cross join lateral (
                            select dst_qid as next, edge_type, edge_type || ':out' as how
                            from curated.edge where src_qid = s.qid
                            union all
                            select src_qid, edge_type, edge_type || ':in'
                            from curated.edge where dst_qid = s.qid and edge_type <> 'nearby'
                          ) n
                          where s.depth < 3
                            and n.next <> all (s.path)
                            and not exists (select from curated.suggestion_exception x where x.qid = n.next)
                            and not (s.near and n.edge_type = 'nearby')
                        ),
                        ends as materialized (
                          select distinct s.qid
                          from step s
                          join curated.suggestion g on g.qid = s.qid
                          where s.depth >= 2
                            and not exists (select from step one where one.depth = 1 and one.qid = s.qid)
                        ),
                        way as materialized (
                          select s.qid as end_qid, s.path, s.how, s.depth, s.near
                          from step s
                          join ends e on e.qid = s.qid
                          where s.depth >= 2
                        ),
                        on_the_way as materialized (
                          select m.qid,
                                 (select count(*) from curated.edge
                                  where src_qid = m.qid and edge_type <> 'nearby')
                                 + (select count(*) from curated.edge
                                    where dst_qid = m.qid and edge_type <> 'nearby') as links
                          from (select distinct unnest(path[2 : depth]) as qid from way) m
                        ),
                        ranked as materialized (
                          select w.end_qid, w.path, w.how, w.depth, w.near, max(o.links) as widest
                          from way w
                          cross join lateral unnest(w.path[2 : w.depth]) as m(qid)
                          join on_the_way o on o.qid = m.qid
                          group by w.end_qid, w.path, w.how, w.depth, w.near
                        ),
                        best as materialized (
                          select distinct on (end_qid) *
                          from ranked
                          order by end_qid, near, widest, depth, path collate "C", how collate "C"
                        ),
                        numbered as materialized (
                          select *, row_number() over (partition by path[2]
                                                       order by near, widest, depth, path collate "C") as nth
                          from best
                        )
                        select path, how
                        from numbered
                        where nth <= 2
                        order by near, widest, depth, path collate "C"
                        limit 5
                        """)
                .param("qid", qid)
                .query((rs, row) -> steps(strings(rs, "path"), strings(rs, "how")))
                .list();
    }

    /**
     * The links of a way. {@code path} holds the items from the start to the end, {@code how} one entry for each link,
     * such as {@code architect:in}.
     */
    private static List<Step> steps(String[] path, String[] how) {
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < how.length; i++) {
            int colon = how[i].lastIndexOf(':');
            String relation = how[i].substring(0, colon);
            boolean out = how[i].substring(colon + 1).equals("out");
            steps.add(new Step(
                    new EdgeRepository.Edge(path[out ? i : i + 1], path[out ? i + 1 : i], relation), out));
        }
        return steps;
    }

    private static String[] strings(ResultSet rs, String column) throws SQLException {
        return (String[]) rs.getArray(column).getArray();
    }
}
