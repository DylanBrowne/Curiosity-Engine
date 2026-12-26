package com.curiosityengine.api.suggestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The places that may be suggested. Distances are straight lines, in kilometres, and are measured to every one of them:
 * with this few, that is faster than the position index.
 */
@Repository
class SuggestionRepository {

    private static final String ANY = """
            select qid, null::double precision as km
            from curated.suggestion
            order by random()
            limit 1
            """;

    /** The longitude comes first in a point. */
    private static final String DISTANCES = """
            with d as materialized (
                select g.qid, st_distance(i.geog, st_makepoint(:lon, :lat)::geography) / 1000 as km
                from curated.suggestion g
                join curated.item i using (qid)
            )
            """;

    private final JdbcClient jdbc;

    SuggestionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A place and how far it is, which is null if the range has no position. */
    record Pick(String qid, Double km) {
    }

    /** One of the places in the range, each as likely as the others. Both ends belong to the range. */
    Optional<Pick> random(Range range) {
        String sql = ANY;
        if (range.hasPosition()) {
            List<String> ends = new ArrayList<>();
            if (range.minKm() != null) {
                ends.add("km >= :minKm");
            }
            if (range.maxKm() != null) {
                ends.add("km <= :maxKm");
            }
            sql = DISTANCES + "select qid, km from d "
                    + (ends.isEmpty() ? "" : "where " + String.join(" and ", ends))
                    + " order by random() limit 1";
        }
        return query(sql, range)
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

    /** A parameter that the statement does not name is left unused. */
    private JdbcClient.StatementSpec query(String sql, Range range) {
        return jdbc.sql(sql)
                .param("lat", range.lat())
                .param("lon", range.lon())
                .param("minKm", range.minKm())
                .param("maxKm", range.maxKm());
    }
}
