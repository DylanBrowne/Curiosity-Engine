package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.staging.LinkProperties;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Rebuilds the {@code curated} schema from {@code staging}. The steps are set-based SQL, so no rows travel through
 * Java, except in {@link SuggestionBuilder} and {@link HookBuilder}, whose rules are in Java. The OpenStreetMap layer has a
 * license of its own, so {@link OsmLayerBuilder} builds it and nothing here reads it (ADR 0004).
 * {@link MusicLayerBuilder} adds what MusicBrainz knows, {@link BookLayerBuilder} the books,
 * {@link StoryLayerBuilder} the approved history sentences, {@link SuggestionBuilder} the places that may be
 * suggested, and {@link HookBuilder} each place's main hook.
 *
 * <p>{@link #rebuild} deliberately opens no transaction. It deletes the old graph and inserts the
 * new one, and those two halves only make sense together: the caller wraps them in one
 * transaction so readers keep seeing the previous graph until commit, and so a failed or rejected
 * build rolls back to it. The caller also picks the isolation level (a single snapshot of staging).
 */
@Component
public class GraphBuilder {

    private final JdbcClient jdbc;
    private final GraphProperties props;
    private final OsmLayerBuilder osmLayer;
    private final MusicLayerBuilder musicLayer;
    private final BookLayerBuilder bookLayer;
    private final StoryLayerBuilder storyLayer;
    private final SuggestionBuilder suggestions;
    private final HookBuilder hooks;

    public GraphBuilder(JdbcClient jdbc, GraphProperties props, OsmLayerBuilder osmLayer,
            MusicLayerBuilder musicLayer, BookLayerBuilder bookLayer, StoryLayerBuilder storyLayer,
            SuggestionBuilder suggestions, HookBuilder hooks) {
        this.jdbc = jdbc;
        this.props = props;
        this.osmLayer = osmLayer;
        this.musicLayer = musicLayer;
        this.bookLayer = bookLayer;
        this.storyLayer = storyLayer;
        this.suggestions = suggestions;
        this.hooks = hooks;
    }

    /**
     * Replaces the whole curated graph with one built from the current staging data.
     *
     * @param runId the build run, recorded as {@code source_run_id} on every item
     * @throws org.springframework.dao.DataAccessException if a constraint is violated; the caller's
     *         transaction should then roll back
     * @throws IllegalStateException if copying the OpenStreetMap layer fails; roll back then too
     */
    public GraphStats rebuild(long runId) {
        // Everything that references items goes before them.
        hooks.clear();
        suggestions.clear();
        musicLayer.clear();
        bookLayer.clear();
        storyLayer.clear();
        osmLayer.clear();
        jdbc.sql("delete from curated.item_summary").update();
        jdbc.sql("delete from curated.item_image").update();
        jdbc.sql("delete from curated.edge").update();
        jdbc.sql("delete from curated.item").update();

        insertPlaces(runId);
        insertTopics(runId);
        insertSummaries();
        insertImages();
        insertPropertyEdges();
        insertNearbyEdges();
        OsmStats osm = osmLayer.rebuild();
        musicLayer.rebuild();
        bookLayer.rebuild();
        storyLayer.rebuild(); // needs the summaries
        SuggestionStats suggested = suggestions.rebuild(); // needs the summaries and music
        WrittenHookStats written = hooks.rebuild(suggested.notRead()); // last: it chooses from what the others wrote
        return stats(osm, suggested, written);
    }

    private void insertPlaces(long runId) {
        jdbc.sql("""
                insert into curated.item (qid, kind, label, description, geog, wikipedia_en_title,
                                          license, source_run_id)
                select qid, 'place', label, description,
                       ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)::geography,
                       wikipedia_en_title, 'CC0-1.0', :run
                from staging.place
                where retired_at is null
                """).param("run", runId).update();
    }

    /**
     * Topics that count ({@code staging.current_topic_link}) and are not themselves current places (a place
     * wins).
     */
    private void insertTopics(long runId) {
        jdbc.sql("""
                insert into curated.item (qid, kind, label, description, geog, wikipedia_en_title,
                                          license, source_run_id)
                select t.qid, 'topic', t.label, t.description, null, t.wikipedia_en_title,
                       'CC0-1.0', :run
                from staging.topic t
                where t.qid in (select dst_qid from staging.current_topic_link)
                  and not exists (select 1 from curated.item i where i.qid = t.qid)
                """).param("run", runId).update();
    }

    /** Staged Wikipedia summaries of curated items; staging rows for any other QID are left behind. */
    private void insertSummaries() {
        jdbc.sql("""
                insert into curated.item_summary (qid, title, extract, source_url, revision_id, license)
                select s.qid, s.title, s.extract, s.source_url, s.revision_id, s.license
                from staging.wikipedia_summary s
                join curated.item i on i.qid = s.qid
                """).update();
    }

    /** Staged Commons images of curated items; the license rules are re-checked by {@link QualityChecks}. */
    private void insertImages() {
        jdbc.sql("""
                insert into curated.item_image (qid, file_name, thumb_url, original_url, description_url,
                                                license_code, license_name, license_url, attribution_required,
                                                artist, credit)
                select m.qid, m.file_name, m.thumb_url, m.original_url, m.description_url,
                       m.license_code, m.license_name, m.license_url, m.attribution_required,
                       m.artist, m.credit
                from staging.item_image m
                join curated.item i on i.qid = m.qid
                """).update();
    }

    /** Edge types come from {@link LinkProperties#EDGE_TYPES}, passed as parallel arrays. */
    private void insertPropertyEdges() {
        String[] properties = LinkProperties.EDGE_TYPES.keySet().toArray(String[]::new);
        String[] types = LinkProperties.EDGE_TYPES.values().toArray(String[]::new);
        jdbc.sql("""
                insert into curated.edge (src_qid, dst_qid, edge_type, property)
                select l.src_qid, l.dst_qid, m.edge_type, l.property
                from staging.place_link l
                join unnest(:props, :types) as m(property, edge_type) on m.property = l.property
                join curated.item src on src.qid = l.src_qid
                join curated.item dst on dst.qid = l.dst_qid
                where l.src_qid <> l.dst_qid
                """).param("props", properties).param("types", types).update();
    }

    /** Directed: each place gets its own K nearest, so mutual pairs have two rows. */
    private void insertNearbyEdges() {
        jdbc.sql("""
                insert into curated.edge (src_qid, dst_qid, edge_type, distance_m)
                select a.qid, n.qid, 'nearby', n.distance_m
                from curated.item a
                cross join lateral (
                    select b.qid, ST_Distance(b.geog, a.geog) as distance_m
                    from curated.item b
                    where b.kind = 'place'
                      and ST_DWithin(b.geog, a.geog, :radius)
                      and b.qid <> a.qid
                    order by b.geog <-> a.geog
                    limit :k
                ) n
                where a.kind = 'place'
                """).param("radius", props.nearbyRadiusM()).param("k", props.nearbyK()).update();
    }

    private GraphStats stats(OsmStats osm, SuggestionStats suggestions, WrittenHookStats writtenHooks) {
        Map<String, Integer> edgesByType = new LinkedHashMap<>();
        jdbc.sql("select edge_type, count(*) as n from curated.edge group by edge_type order by edge_type")
                .query(rs -> {
                    edgesByType.put(rs.getString("edge_type"), rs.getInt("n"));
                });
        var counts = jdbc.sql("""
                select count(*) filter (where kind = 'place') as places,
                       count(*) filter (where kind = 'topic') as topics
                from curated.item
                """).query().singleRow();
        var links = jdbc.sql("""
                select count(*) as total,
                       count(*) filter (where not exists (select 1 from curated.item i where i.qid = l.dst_qid))
                           as unresolved
                from staging.place_link l
                join staging.place p on p.qid = l.src_qid and p.retired_at is null
                """).query().singleRow();
        var enrichment = jdbc.sql("""
                select count(s.qid) as summaries,
                       count(m.qid) as images,
                       count(s.qid) filter (where i.kind = 'place') as places_with_summary,
                       count(m.qid) filter (where i.kind = 'place') as places_with_image,
                       count(s.qid) filter (where i.kind = 'topic') as topics_with_summary,
                       count(m.qid) filter (where i.kind = 'topic') as topics_with_image
                from curated.item i
                left join curated.item_summary s on s.qid = i.qid
                left join curated.item_image m on m.qid = i.qid
                """).query().singleRow();
        var reasons = jdbc.sql("""
                select (select count(distinct qid) from curated.music_moment) as places_with_moments,
                       (select count(*) from curated.place_hook where kind = 'music') as music_hooks,
                       (select count(*) from curated.place_hook where kind = 'history') as history_hooks,
                       (select count(distinct qid) from curated.book_link where relation = 'about_place')
                           as places_with_books,
                       (select count(distinct qid) from curated.book_link where relation = 'written_by')
                           as topics_with_books
                """).query().singleRow();
        StoryLayerBuilder.LeftOut stories = storyLayer.leftOut();
        return new GraphStats(
                intOf(counts, "places"),
                intOf(counts, "topics"),
                Collections.unmodifiableMap(new TreeMap<>(edgesByType)),
                intOf(links, "total"),
                intOf(links, "unresolved"),
                intOf(enrichment, "summaries"),
                intOf(enrichment, "images"),
                intOf(enrichment, "places_with_summary"),
                intOf(enrichment, "places_with_image"),
                intOf(enrichment, "topics_with_summary"),
                intOf(enrichment, "topics_with_image"),
                osm,
                new ReasonStats(intOf(reasons, "places_with_moments"), intOf(reasons, "music_hooks"),
                        intOf(reasons, "places_with_books"), intOf(reasons, "topics_with_books"),
                        intOf(reasons, "history_hooks"), stories.unapproved(), stories.stale()),
                suggestions,
                writtenHooks);
    }

    private static int intOf(Map<String, Object> row, String column) {
        return ((Number) row.get(column)).intValue();
    }
}
