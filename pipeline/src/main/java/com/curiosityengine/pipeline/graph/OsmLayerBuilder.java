package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Copies the OpenStreetMap data that may be shown from {@code staging} to the {@code osm_*} tables of
 * {@code curated}. It is the only class of the build that reads staging's OpenStreetMap tables, and it writes
 * no other table. That keeps the ODbL to those tables (ADR 0004).
 *
 * <p>Every feature is copied with all its columns, but a linked feature can be a neighbour or a tenant of the place,
 * and a wrong address is worse than a missing one. So a reader has to ask {@code curated.osm_link.show_visit} before
 * it shows a feature's address, website, opening hours or wheelchair access. The column is true only for a main link
 * whose name check ({@code visit_check}) trusts it, of a place that is not on the {@code never} list of
 * {@link SuggestionProperties}. The list hides the visit info of the places somebody put on it, such as private
 * homes. A home that nobody has put on it, and whose name fits, is marked as fit to show.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction. Both steps run in the transaction of
 * the build, so a rejected build brings the previous layer back together with the previous graph.
 */
@Component
class OsmLayerBuilder {

    /**
     * The links to copy: those not held back, of a place in the graph. An item can also be a topic that used to
     * be a place, and staging may still have its links, so the kind is checked too. Features and links are both
     * chosen with this, so that they always agree.
     */
    private static final String SHOWN_LINKS = """
            select l.qid, l.feature_id, l.found_by, l.is_main, l.distance_m, l.visit_check, l.license
            from staging.osm_link l
            join curated.item i on i.qid = l.qid and i.kind = 'place'
            where l.held_back_reason is null
            """;

    private final JdbcClient jdbc;
    private final SuggestionProperties suggestions;

    OsmLayerBuilder(JdbcClient jdbc, SuggestionProperties suggestions) {
        this.suggestions = suggestions;
        this.jdbc = jdbc;
    }

    /** Empties the layer. Call it before the items are deleted, because the links reference them. */
    void clear() {
        jdbc.sql("delete from curated.osm_link").update(); // first: it references the features
        jdbc.sql("delete from curated.osm_feature").update();
        jdbc.sql("delete from curated.osm_extract").update();
    }

    /**
     * Fills the empty layer. Call it after the items are inserted, because they decide what is copied.
     *
     * @throws IllegalStateException if the copy fails. The run log stores its message, so it does not repeat what
     *         the database said, because that can quote a feature. The original is kept as the cause.
     */
    OsmStats rebuild() {
        try {
            insertFeatures();
            insertLinks();
            insertExtracts();
            return stats();
        } catch (RuntimeException e) {
            throw new IllegalStateException("copying the OpenStreetMap layer failed (%s); the log has the details"
                    .formatted(e.getClass().getSimpleName()), e);
        }
    }

    private void insertFeatures() {
        jdbc.sql("""
                insert into curated.osm_feature (feature_id, osm_type, osm_id, osm_url, version, name, geom,
                                                 opening_hours, website, wheelchair, addr_housenumber, addr_street,
                                                 addr_unit, addr_city, addr_state, addr_postcode,
                                                 extract_id, license)
                select f.feature_id, f.osm_type, f.osm_id,
                       'https://www.openstreetmap.org/' || f.osm_type || '/' || f.osm_id,
                       f.version, f.name, f.geom,
                       f.opening_hours, f.website, f.wheelchair, f.addr_housenumber, f.addr_street,
                       f.addr_unit, f.addr_city, f.addr_state, f.addr_postcode,
                       f.extract_id, f.license
                from staging.osm_feature f
                where f.feature_id in (select shown.feature_id from (%s) shown)
                """.formatted(SHOWN_LINKS)).update();
    }

    /** A link without a check is hidden: {@code null in (...)} is null, which the column does not take. */
    private void insertLinks() {
        jdbc.sql("""
                insert into curated.osm_link (qid, feature_id, found_by, is_main, distance_m, license, show_visit)
                select shown.qid, shown.feature_id, shown.found_by, shown.is_main, shown.distance_m, shown.license,
                       coalesce(shown.visit_check in ('names_fit', 'confirmed'), false)
                           and shown.qid <> all(cast(:never as text[]))
                from (%s) shown
                """.formatted(SHOWN_LINKS))
                .param("never", suggestions.never().keySet().toArray(String[]::new))
                .update();
    }

    /** Staging only has the ID of each region's snapshot. Its address and time are in raw. */
    private void insertExtracts() {
        jdbc.sql("""
                insert into curated.osm_extract (region_code, extract_id, source_url, snapshot_at, license)
                select s.region_code, s.extract_id, r.source_url, r.snapshot_at, s.license
                from staging.osm_extract s
                join raw.osm_extract r on r.id = s.extract_id
                """).update();
    }

    /** A place has at most one main feature, so counting main links counts places. */
    private OsmStats stats() {
        return jdbc.sql("""
                select count(distinct l.qid) as with_link,
                       count(*) filter (where l.is_main and ST_Dimension(f.geom) = 2) as with_outline,
                       count(*) filter (where l.show_visit) as with_visit_info
                from curated.osm_link l
                join curated.osm_feature f on f.feature_id = l.feature_id
                """).query((rs, n) -> new OsmStats(rs.getInt("with_link"), rs.getInt("with_outline"),
                        rs.getInt("with_visit_info"))).single();
    }
}
