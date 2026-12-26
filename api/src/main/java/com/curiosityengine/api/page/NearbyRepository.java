package com.curiosityengine.api.page;

import com.curiosityengine.api.DiscoveryProperties;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Picks places worth going to around a place, anew at each request (ADR 0012). Only places that may be suggested are
 * among them, so no school, no closed place and none that nobody may enter.
 */
@Repository
class NearbyRepository {

    private static final int PLACES = 8;

    private static final int WITHIN_METERS = 5000;

    private final JdbcClient jdbc;

    private final EdgeRepository edges;

    private final ContentRepository content;

    private final int littleKnown;

    NearbyRepository(JdbcClient jdbc, EdgeRepository edges, ContentRepository content, DiscoveryProperties discovery) {
        this.jdbc = jdbc;
        this.edges = edges;
        this.content = content;
        this.littleKnown = (int) Math.round(PLACES * discovery.littleKnownShare());
    }

    /**
     * Up to 8 places within 5 km, closest first. A share of them has no hook. If there are too few of one kind, the
     * other fills in. A topic has no position, and so no places nearby.
     */
    List<Neighbor> nearby(String qid) {
        record Row(String qid, int distanceMeters) {
        }
        // Each place gets a random turn within its kilometer. The first turn of every kilometer comes before the second
        // of any, so the list reaches as far as there are places, and starts close by.
        List<Row> rows = jdbc.sql("""
                        with near as materialized (
                            select g.qid, g.has_hook, st_distance(i.geog, here.geog) as meters
                            from curated.item here
                            join curated.item i on st_dwithin(i.geog, here.geog, :within)
                            join curated.suggestion g on g.qid = i.qid
                            where here.qid = :qid and i.qid <> :qid
                        ),
                        by_kilometer as (
                            select qid, has_hook, meters, greatest(ceil(meters / 1000), 1) as kilometer
                            from near
                        ),
                        with_turn as (
                            select *, row_number() over (partition by has_hook, kilometer order by random()) as turn
                            from by_kilometer
                        ),
                        in_order as (
                            select *, row_number() over (partition by has_hook order by turn, kilometer) as nth
                            from with_turn
                        ),
                        picked as (
                            select qid, meters
                            from in_order
                            order by nth > case when has_hook then :withHook else :littleKnown end, turn, kilometer
                            limit :places
                        )
                        select qid, meters
                        from picked
                        order by meters, qid collate "C"
                        """)
                .param("qid", qid)
                .param("within", WITHIN_METERS)
                .param("withHook", PLACES - littleKnown)
                .param("littleKnown", littleKnown)
                .param("places", PLACES)
                .query((rs, row) -> new Row(rs.getString("qid"), (int) Math.round(rs.getDouble("meters"))))
                .list();
        List<String> qids = rows.stream().map(Row::qid).toList();
        Map<String, SmallItem> items = edges.byQid(qids);
        Map<String, Hook> hooks = content.hooks(qids);
        return rows.stream()
                .map(row -> new Neighbor(items.get(row.qid()), row.distanceMeters(), hooks.get(row.qid())))
                .toList();
    }
}
