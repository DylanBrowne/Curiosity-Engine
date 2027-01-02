package com.curiosityengine.api.suggestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The places that may be suggested. Distances are straight lines, in kilometers, and are measured to every one of them:
 * with this few, that is faster than the position index.
 */
@Repository
class SuggestionRepository {

    /**
     * How one of the places that fit is picked: by even chance among those of the wanted kind, with a hook or little
     * known, and among the others only if there is none (ADR 0012). What a better pick needs to know about a place comes
     * from the pipeline, as a column of {@code curated.suggestion} (ADR 0009).
     */
    private static final String PICK_ONE = " order by (has_hook <> :littleKnown) desc, random() limit 1";

    private static final String NO_DISTANCES = """
            with d as (
                select g.qid, g.has_hook, null::double precision as km
                from curated.suggestion g
            )
            """;

    /** The longitude comes first in a point. */
    private static final String DISTANCES = """
            with d as materialized (
                select g.qid, g.has_hook, st_distance(i.geog, st_makepoint(:lon, :lat)::geography) / 1000 as km
                from curated.suggestion g
                join curated.item i using (qid)
            )
            """;

    /** In a fixed order, so that two answers from the same graph are the same. */
    private static final String POSITIONS = """
            select g.qid, st_y(i.geog::geometry) as lat, st_x(i.geog::geometry) as lon
            from curated.suggestion g
            join curated.item i using (qid)
            order by g.qid
            """;

    /** 5 decimals of a degree, about a meter. */
    private static final double DECIMALS = 1e5;

    private final JdbcClient jdbc;

    SuggestionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A place and how far it is, which is null if the range has no position. */
    record Pick(String qid, Double km) {
    }

    /**
     * One of the places in the range. Both ends belong to it.
     *
     * @param littleKnown whether a place without a hook is wanted, or one with a hook
     */
    Optional<Pick> random(Range range, boolean littleKnown) {
        List<String> ends = new ArrayList<>();
        if (range.minKm() != null) {
            ends.add("km >= :minKm");
        }
        if (range.maxKm() != null) {
            ends.add("km <= :maxKm");
        }
        String sql = (range.hasPosition() ? DISTANCES : NO_DISTANCES) + "select qid, km from d"
                + (ends.isEmpty() ? "" : " where " + String.join(" and ", ends)) + PICK_ONE;
        return query(sql, range)
                .param("littleKnown", littleKnown)
                .query((row, number) -> new Pick(row.getString("qid"), row.getObject("km", Double.class)))
                .optional();
    }

    /**
     * How far the place is that misses the range by the least. Empty if no place may be suggested at all. The range
     * must have at least one end.
     */
    Optional<Double> closest(Range range) {
        List<String> misses = new ArrayList<>();
        if (range.minKm() != null) {
            misses.add(":minKm - km");
        }
        if (range.maxKm() != null) {
            misses.add("km - :maxKm");
        }
        return query(DISTANCES + "select km from d order by greatest(" + String.join(", ", misses) + ") limit 1", range)
                .query(Double.class)
                .optional();
    }

    /** Where every place is that may be suggested. Empty if there is none. */
    List<PlacePosition> positions() {
        return jdbc.sql(POSITIONS)
                .query((row, number) -> new PlacePosition(
                        row.getString("qid"), rounded(row.getDouble("lat")), rounded(row.getDouble("lon"))))
                .list();
    }

    private static double rounded(double degrees) {
        return Math.round(degrees * DECIMALS) / DECIMALS;
    }

    /** A parameter that the statement does not name is left unused. */
    private JdbcClient.StatementSpec query(String sql, Range range) {
        return jdbc.sql(sql)
                .param("lat", range.lat())
                .param("lon", range.lon())
                .param("minKm", range.minKm())
                .param("maxKm", range.maxKm());
    }
}
