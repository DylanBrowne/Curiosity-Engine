package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.DiscoveryProperties;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Picks suggested places in a part of the map, anew at each request: spread over it in fields (ADR 0014), and with the
 * mix of ADR 0012. Every suggested place is looked at: with this few, that is faster than the position index.
 */
@Repository
class SectionRepository {

    private static final int PLACES = 8;

    /**
     * The section is divided into 4 by 4 fields. Each place gets a random turn within its field, and the first turn of
     * every field comes before the second of any. So the crowd does not push out the places that stand alone. The order
     * of the fields is random: there are more fields than places, and with a fixed order the last ones would hardly ever
     * get a turn. The counts are of all places in the section and of those that are still open: not excluded, or wanted.
     */
    private static final String PICK = """
            with suggested as (
                select g.qid, g.has_hook, st_x(i.geog::geometry) as lon, st_y(i.geog::geometry) as lat
                from curated.suggestion g
                join curated.item i using (qid)
            ),
            side as (
                -- Without sides, the smallest section that holds them all.
                select coalesce(cast(:west as double precision), min(lon)) as west,
                       coalesce(cast(:south as double precision), min(lat)) as south,
                       coalesce(cast(:east as double precision), max(lon)) as east,
                       coalesce(cast(:north as double precision), max(lat)) as north
                from suggested
            ),
            inside as materialized (
                -- A section without width is one column of fields, one without height one row. A place on the east or
                -- north side belongs to the last field. coalesce is inside least, because least skips a null.
                select s.qid, s.has_hook, coalesce(s.qid = cast(:include as text), false) as wanted,
                       least(coalesce(floor((s.lon - west) / nullif(east - west, 0) * 4), 0), 3) as x,
                       least(coalesce(floor((s.lat - south) / nullif(north - south, 0) * 4), 0), 3) as y
                from suggested s, side
                where s.lon between west and east and s.lat between south and north
            ),
            still_open as (
                select * from inside
                where wanted or qid <> all (cast(:exclude as text[]))
            ),
            with_turn as (
                -- The wanted place has the first turn, so it counts as one of its field and of its kind.
                select *, row_number() over (partition by has_hook, x, y order by wanted desc, random()) as turn
                from still_open
            ),
            in_order as (
                -- Within one turn every row is from another field, so random() shuffles the fields.
                select *, row_number() over (partition by has_hook order by turn, wanted desc, random()) as nth
                from with_turn
            ),
            picked as (
                select qid,
                       row_number() over (
                           order by wanted desc,
                                    nth > case when has_hook then :withHook else :littleKnown end, turn, random()
                       ) as place
                from in_order
                order by place
                limit :places
            )
            select array(select qid from picked order by place) as qids,
                   (select count(*) from inside) as inside,
                   (select count(*) from still_open) as open,
                   exists (select from suggested) as any_suggested
            """;

    private final JdbcClient jdbc;

    private final int littleKnown;

    SectionRepository(JdbcClient jdbc, DiscoveryProperties discovery) {
        this.jdbc = jdbc;
        this.littleKnown = (int) Math.round(PLACES * discovery.littleKnownShare());
    }

    /**
     * @param qids         the picked places
     * @param total        how many suggested places lie in the section
     * @param open         how many of them could be picked
     * @param anySuggested whether any place may be suggested at all, in the section or not
     */
    record Picks(List<String> qids, int total, int open, boolean anySuggested) {
    }

    /**
     * Up to 8 places in the section. Its sides belong to it. A share of them has no hook. If there are too few of one
     * kind, the other fills in.
     *
     * @param include a place that comes first if it is suggested and lies in the section, or null
     * @param exclude places that are left out, except the wanted one
     */
    Picks pick(Section section, @Nullable String include, Collection<String> exclude) {
        return jdbc.sql(PICK)
                .param("west", section.west())
                .param("south", section.south())
                .param("east", section.east())
                .param("north", section.north())
                .param("withHook", PLACES - littleKnown)
                .param("littleKnown", littleKnown)
                .param("places", PLACES)
                .param("include", include)
                // As an array, which may be empty. A list would become "in (...)", which may not.
                .param("exclude", exclude.toArray(String[]::new))
                .query((rs, row) -> new Picks(
                        List.of((String[]) rs.getArray("qids").getArray()),
                        rs.getInt("inside"),
                        rs.getInt("open"),
                        rs.getBoolean("any_suggested")))
                .single();
    }
}
