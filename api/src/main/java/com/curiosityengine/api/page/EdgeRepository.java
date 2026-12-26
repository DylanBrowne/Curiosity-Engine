package com.curiosityengine.api.page;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the links between items. It asks for all items and all sources of a list at once, so that a page takes the same
 * number of queries however many links it has.
 */
@Repository
class EdgeRepository {

    private final JdbcClient jdbc;

    EdgeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A link as stored: {@code srcQid} is the item that states it. */
    record Edge(String srcQid, String dstQid, String relation) {
    }

    /** The links a page lists, and how many there are in all. */
    record Connected(List<Link> links, int total) {
    }

    /** Up to 20 links in both directions, without {@code nearby}, the most telling relation first. */
    Connected connected(String qid) {
        record Row(Edge edge, boolean out, String otherQid, int total) {
        }
        // A relation that is not in the list has no position in it, and so comes last.
        // Labels are compared by code point, so that the order is the same on every computer.
        List<Row> rows = jdbc.sql("""
                        with link as (
                            select src_qid, dst_qid, edge_type, true as is_out, dst_qid as other_qid
                            from curated.edge
                            where src_qid = :qid and edge_type <> 'nearby'
                            union all
                            select src_qid, dst_qid, edge_type, false, src_qid
                            from curated.edge
                            where dst_qid = :qid and edge_type <> 'nearby'
                        )
                        select l.src_qid, l.dst_qid, l.edge_type, l.is_out, l.other_qid, count(*) over () as total
                        from link l
                        join curated.item i on i.qid = l.other_qid
                        order by array_position(array['recorded_here', 'architect', 'creator', 'named_after',
                                                      'commemorates', 'main_subject', 'genre', 'architectural_style',
                                                      'part_of'], l.edge_type),
                                 i.label collate "C", i.qid collate "C", l.edge_type, l.is_out desc
                        limit 20
                        """)
                .param("qid", qid)
                .query((rs, row) -> new Row(
                        new Edge(rs.getString("src_qid"), rs.getString("dst_qid"), rs.getString("edge_type")),
                        rs.getBoolean("is_out"),
                        rs.getString("other_qid"),
                        rs.getInt("total")))
                .list();
        Map<String, SmallItem> items = byQid(rows.stream().map(Row::otherQid).toList());
        Map<Edge, Source> sources = sources(rows.stream().map(Row::edge).toList());
        List<Link> links = rows.stream()
                .map(row -> new Link(
                        row.edge().relation(),
                        row.out() ? "out" : "in",
                        items.get(row.otherQid()),
                        sources.get(row.edge())))
                .toList();
        return new Connected(links, rows.isEmpty() ? 0 : rows.getFirst().total());
    }

    /** Up to 8 places, closest first. */
    List<Neighbor> nearby(String qid) {
        record Row(String qid, int distanceMeters) {
        }
        // Each place has rows of its own nearest places, so the rows that lead to this one are not read.
        List<Row> rows = jdbc.sql("""
                        select dst_qid, distance_m
                        from curated.edge
                        where src_qid = :qid and edge_type = 'nearby'
                        order by distance_m, dst_qid collate "C"
                        limit 8
                        """)
                .param("qid", qid)
                .query((rs, row) -> new Row(rs.getString("dst_qid"), (int) Math.round(rs.getDouble("distance_m"))))
                .list();
        Map<String, SmallItem> items = byQid(rows.stream().map(Row::qid).toList());
        return rows.stream().map(row -> new Neighbor(items.get(row.qid()), row.distanceMeters())).toList();
    }

    /** One entry for each of these IDs that the graph has, in no order that means anything. */
    List<SmallItem> smallItems(Collection<String> qids) {
        return jdbc.sql("""
                        select i.qid, i.kind, i.label, i.description,
                               exists (select from curated.item_summary s where s.qid = i.qid)
                               or exists (select from curated.item_image p where p.qid = i.qid)
                               or exists (select from curated.music_moment m where m.qid = i.qid)
                               or exists (select from curated.book_link b where b.qid = i.qid) as has_content
                        from curated.item i
                        where i.qid = any(:qids)
                        """)
                .param("qids", qids.toArray(String[]::new))
                .query((rs, row) -> new SmallItem(
                        rs.getString("qid"),
                        rs.getString("kind"),
                        rs.getString("label"),
                        rs.getString("description"),
                        rs.getBoolean("has_content")))
                .list();
    }

    /**
     * Where each of these links comes from. A link to an artist comes from the best music moment of that artist at the
     * place; every other link, {@code nearby} too, from the Wikidata page of the item it starts from.
     */
    Map<Edge, Source> sources(Collection<Edge> edges) {
        List<Edge> wanted = edges.stream().distinct().toList();
        return jdbc.sql("""
                        select e.src_qid, e.dst_qid, e.relation, i.license, m.source_url, m.license as moment_license
                        from unnest(:srcQids, :dstQids, :relations) as e(src_qid, dst_qid, relation)
                        join curated.item i on i.qid = e.src_qid
                        left join lateral (
                            select source_url, license
                            from curated.music_moment
                            where e.relation = 'recorded_here' and qid = e.src_qid and artist_qid = e.dst_qid
                            order by position
                            limit 1
                        ) m on true
                        """)
                .param("srcQids", wanted.stream().map(Edge::srcQid).toArray(String[]::new))
                .param("dstQids", wanted.stream().map(Edge::dstQid).toArray(String[]::new))
                .param("relations", wanted.stream().map(Edge::relation).toArray(String[]::new))
                .query((rs, row) -> {
                    Edge edge = new Edge(rs.getString("src_qid"), rs.getString("dst_qid"), rs.getString("relation"));
                    String momentUrl = rs.getString("source_url");
                    Source source = momentUrl == null
                            ? Sources.wikidata(edge.srcQid(), rs.getString("license"))
                            : Sources.musicBrainz(momentUrl, rs.getString("moment_license"));
                    return Map.entry(edge, source);
                })
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** The same entries as {@link #smallItems}, each under its ID. */
    Map<String, SmallItem> byQid(List<String> qids) {
        return smallItems(qids).stream().collect(Collectors.toMap(SmallItem::qid, Function.identity()));
    }
}
