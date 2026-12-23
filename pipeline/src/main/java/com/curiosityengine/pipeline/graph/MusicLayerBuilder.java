package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Copies what MusicBrainz knows about the places of the graph from {@code staging} to {@code curated}: their music
 * moments and closing dates. It also links each place to the artists of its moments.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: both steps run in that of the build.
 */
@Component
class MusicLayerBuilder {

    private final JdbcClient jdbc;

    MusicLayerBuilder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empties the tables. Call it before the items are deleted, because the rows reference them. */
    void clear() {
        jdbc.sql("delete from curated.music_moment").update();
        jdbc.sql("delete from curated.venue_end").update();
    }

    /**
     * Fills the empty tables and adds the edges. Call it after the items are inserted, because they decide what is
     * copied, and before the edges are counted.
     */
    void rebuild() {
        insertMoments();
        insertVenueEnds();
        insertArtistEdges();
    }

    /**
     * An item can also be a topic that used to be a place, and staging may still have its moments, so the kind is
     * checked too. An artist who is not in the graph keeps the name and the MusicBrainz ID, but loses the Wikidata ID
     * ({@code artist_qid}) that a reader would follow.
     */
    private void insertMoments() {
        jdbc.sql("""
                insert into curated.music_moment (qid, position, kind, artist_name, artist_mbid, artist_qid, title,
                                                  happened_on, happened_year, text, source_url, license)
                select m.qid, m.position, m.kind, m.artist_name, m.artist_mbid, artist.qid, m.title,
                       m.happened_on, m.happened_year, m.text, m.source_url, m.license
                from staging.music_moment m
                join curated.item place on place.qid = m.qid and place.kind = 'place'
                left join curated.item artist on artist.qid = m.artist_qid
                """).update();
    }

    private void insertVenueEnds() {
        jdbc.sql("""
                insert into curated.venue_end (qid, ended_on, source_url, license)
                select e.qid, e.ended_on, e.source_url, e.license
                from staging.venue_end e
                join curated.item place on place.qid = e.qid and place.kind = 'place'
                """).update();
    }

    /**
     * Distinct, because an item can hold two MusicBrainz artist IDs, so two moments of a place can name the same
     * artist.
     */
    private void insertArtistEdges() {
        jdbc.sql("""
                insert into curated.edge (src_qid, dst_qid, edge_type)
                select distinct m.qid, m.artist_qid, 'recorded_here'
                from curated.music_moment m
                where m.artist_qid is not null and m.artist_qid <> m.qid
                """).update();
    }
}
