package com.curiosityengine.api.page;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads visit information. The only class of the API that reads the OpenStreetMap tables. */
@Repository
class VisitRepository {

    private final JdbcClient jdbc;

    VisitRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empty if the place has no feature that may be shown, or the feature has nothing to say. */
    Optional<Visit> visit(String qid) {
        // The schema sees to the rest: only a main link can have show_visit, a place has at most one main link, and a
        // website starts with http:// or https://.
        // The snapshot is the oldest of all regions, so the data is never said to be newer than it is.
        // Opening hours are not read, because nobody has checked them.
        return jdbc.sql("""
                        select f.name, f.website, f.wheelchair, f.addr_housenumber, f.addr_street, f.addr_unit,
                               f.addr_city, f.addr_state, f.addr_postcode, f.osm_url, f.license,
                               (select min(snapshot_at) from curated.osm_extract) as snapshot_at
                        from curated.osm_link l
                        join curated.osm_feature f using (feature_id)
                        where l.qid = :qid
                          and l.show_visit
                          and num_nonnulls(f.addr_street, f.website, f.wheelchair) > 0
                        """)
                .param("qid", qid)
                .query((rs, row) -> visit(rs))
                .optional();
    }

    private static Visit visit(ResultSet rs) throws SQLException {
        OffsetDateTime snapshotAt = rs.getObject("snapshot_at", OffsetDateTime.class);
        return new Visit(
                rs.getString("name"),
                address(rs),
                rs.getString("website"),
                rs.getString("wheelchair"),
                snapshotAt == null ? null : snapshotAt.toInstant(),
                Sources.openStreetMap(rs.getString("osm_url"), rs.getString("license")));
    }

    private static Address address(ResultSet rs) throws SQLException {
        String street = rs.getString("addr_street");
        if (street == null) {
            return null;
        }
        return new Address(
                rs.getString("addr_housenumber"),
                street,
                rs.getString("addr_unit"),
                rs.getString("addr_city"),
                rs.getString("addr_state"),
                rs.getString("addr_postcode"));
    }
}
