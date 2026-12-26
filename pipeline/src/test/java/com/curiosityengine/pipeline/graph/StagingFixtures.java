package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.raw.RawOsmRepository;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Test helper that writes staging rows and clears the graph-related tables. The build is global
 * and the test database is shared, so graph tests start from nothing with {@link #clearAll}.
 */
public class StagingFixtures {

    private final JdbcClient jdbc;

    public StagingFixtures(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void clearAll() {
        // What references curated.item goes before it: hooks, stories, music, books, enrichment, OpenStreetMap links
        // and suggestions.
        jdbc.sql("delete from curated.place_hook").update();
        jdbc.sql("delete from curated.story_hook").update();
        jdbc.sql("delete from staging.story_hook").update();
        jdbc.sql("delete from curated.music_moment").update();
        jdbc.sql("delete from curated.venue_end").update();
        jdbc.sql("delete from curated.book_link").update(); // references curated.book
        jdbc.sql("delete from curated.book").update();
        jdbc.sql("delete from curated.osm_link").update(); // also references curated.osm_feature
        jdbc.sql("delete from curated.osm_feature").update();
        jdbc.sql("delete from curated.osm_extract").update();
        jdbc.sql("delete from curated.item_summary").update();
        jdbc.sql("delete from curated.item_image").update();
        jdbc.sql("delete from staging.wikipedia_summary").update();
        jdbc.sql("delete from staging.item_image").update();
        jdbc.sql("delete from staging.osm_link").update(); // references staging.osm_feature
        jdbc.sql("delete from staging.osm_feature").update();
        jdbc.sql("delete from staging.osm_extract").update();
        jdbc.sql("delete from curated.edge").update();
        jdbc.sql("delete from curated.suggestion").update();
        jdbc.sql("delete from curated.suggestion_exception").update();
        jdbc.sql("delete from curated.item").update();
        jdbc.sql("delete from staging.book_link").update(); // references staging.book
        jdbc.sql("delete from staging.book").update();
        jdbc.sql("delete from staging.place_link").update();
        jdbc.sql("delete from staging.place").update();
        jdbc.sql("delete from staging.topic").update();
    }

    public void place(String qid, double lat, double lon, long runId) {
        jdbc.sql("""
                insert into staging.place (qid, region_code, label, label_lang, latitude, longitude,
                                           instance_of, source_run_id)
                values (:q, 'graph-test', :l, 'en', :lat, :lon, array['Q1'], :r)
                """).param("q", qid).param("l", "Label " + qid).param("lat", lat).param("lon", lon)
                .param("r", runId).update();
    }

    public void retire(String qid) {
        jdbc.sql("update staging.place set retired_at = now() where qid = :q").param("q", qid).update();
    }

    public void topic(String qid, long runId) {
        jdbc.sql("""
                insert into staging.topic (qid, label, label_lang, instance_of, source_run_id)
                values (:q, :l, 'en', array['Q2'], :r)
                """).param("q", qid).param("l", "Topic " + qid).param("r", runId).update();
    }

    /** Stages a topic that is a human, by Wikidata's P31. */
    public void person(String qid, long runId) {
        topic(qid, runId);
        jdbc.sql("update staging.topic set instance_of = array['Q5'] where qid = :q").param("q", qid).update();
    }

    /** Stages an ID that Wikidata gives a staged place in another catalog. */
    public void placeExternalId(String qid, String property, String value) {
        jdbc.sql("insert into staging.place_external_id (qid, property, value) values (:q, :p, :v)")
                .param("q", qid).param("p", property).param("v", value).update();
    }

    /** Same as {@link #placeExternalId}, for a staged topic. */
    public void topicExternalId(String qid, String property, String value) {
        jdbc.sql("insert into staging.topic_external_id (qid, property, value) values (:q, :p, :v)")
                .param("q", qid).param("p", property).param("v", value).update();
    }

    public void link(String src, String property, String dst) {
        jdbc.sql("insert into staging.place_link (src_qid, property, dst_qid) values (:s, :p, :d)")
                .param("s", src).param("p", property).param("d", dst).update();
    }

    /** Stages an invented recording session of the artist as the place's first music moment. */
    public void artistMoment(String qid, String artistQid, long runId) {
        moment(qid, 1, "session", "mbid-" + artistQid, artistQid, runId);
    }

    /**
     * Stages an invented music moment from 1963, whose text is {@code "Moment <position> of <qid>."}.
     *
     * @param kind       {@code release}, {@code session} or {@code event}
     * @param artistMbid null for a moment without an artist; a session must have one
     * @param artistQid  null if Wikidata has no item for the artist
     */
    public void moment(String qid, int position, String kind, String artistMbid, String artistQid, long runId) {
        jdbc.sql("""
                insert into staging.music_moment (qid, position, kind, artist_name, artist_mbid, artist_qid, title,
                                                  happened_year, text, source_url, source_run_id)
                values (:q, :position, :kind, :name, :mbid, :artist, :title, 1963, :text, :url, :r)
                """).param("q", qid).param("position", position).param("kind", kind)
                .param("name", artistMbid == null ? null : "Artist " + artistMbid).param("mbid", artistMbid)
                .param("artist", artistQid).param("title", kind.equals("session") ? null : "Title " + position)
                .param("text", "Moment " + position + " of " + qid + ".")
                .param("url", "https://musicbrainz.org/" + kind + "/" + qid + "-" + position)
                .param("r", runId).update();
    }

    /** Same as {@link #moment}, but the record names the single day it happened. */
    public void moment(String qid, int position, String kind, String artistMbid, String artistQid, LocalDate day,
            long runId) {
        moment(qid, position, kind, artistMbid, artistQid, runId);
        jdbc.sql("""
                update staging.music_moment set happened_on = :day, happened_year = :year
                where qid = :q and position = :position
                """).param("day", day).param("year", day.getYear()).param("q", qid).param("position", position)
                .update();
    }

    /** Sets how many Wikipedias and sister sites have a page about a staged topic. */
    public void sitelinks(String qid, int count) {
        jdbc.sql("update staging.topic set sitelinks = :n where qid = :q").param("n", count).param("q", qid).update();
    }

    /** Sets the Wikidata types (P31) of a staged place. */
    public void placeTypes(String qid, String... types) {
        jdbc.sql("update staging.place set instance_of = :types where qid = :q")
                .param("types", types).param("q", qid).update();
    }

    /** Stages the date a venue closed: a year, a month or a day. */
    public void venueEnd(String qid, String endedOn, long runId) {
        jdbc.sql("insert into staging.venue_end (qid, ended_on, source_url, source_run_id) values (:q, :on, :url, :r)")
                .param("q", qid).param("on", endedOn).param("url", "https://musicbrainz.org/place/" + qid)
                .param("r", runId).update();
    }

    /** Stages an invented book from 1950, titled {@code "Book " + workKey}. */
    public void book(String workKey, long runId) {
        jdbc.sql("""
                insert into staging.book (work_key, title, authors, first_publish_year, source_url, source_run_id)
                values (:w, :t, array[:a], 1950, :url, :r)
                """).param("w", workKey).param("t", "Book " + workKey).param("a", "Author of " + workKey)
                .param("url", "https://openlibrary.org/works/" + workKey).param("r", runId).update();
    }

    /**
     * Stages that a book, staged with {@link #book}, belongs to an item.
     *
     * @param relation {@code about_place} or {@code written_by}
     */
    public void bookLink(String qid, String workKey, String relation, int position) {
        jdbc.sql("insert into staging.book_link (qid, work_key, relation, position) values (:q, :w, :rel, :pos)")
                .param("q", qid).param("w", workKey).param("rel", relation).param("pos", position).update();
    }

    /**
     * Stages the sentence that a picker chose for a place, from revision 42 of its article, which is that of
     * {@link #summary}.
     */
    public void storyHook(String qid, String sentence, String model, int promptVersion, long runId) {
        jdbc.sql("""
                insert into staging.story_hook (qid, sentence, sentence_no, revision_id, source_url, license, model,
                                                prompt_version, source_run_id)
                values (:q, :sentence, 1, 42, :url, 'CC-BY-SA-4.0', :model, :version, :r)
                """).param("q", qid).param("sentence", sentence)
                .param("url", "https://en.wikipedia.org/wiki/Title_" + qid)
                .param("model", model).param("version", promptVersion).param("r", runId).update();
    }

    /** Stages Wikidata's claim that {@code featureId}, such as {@code w123}, is the place on OpenStreetMap. */
    public void osmClaim(String qid, String featureId) {
        jdbc.sql("insert into staging.place_osm_claim (qid, feature_id) values (:q, :f)")
                .param("q", qid).param("f", featureId).update();
    }

    /**
     * Makes an invented OpenStreetMap snapshot the region's current one.
     *
     * @param day the snapshot's date, such as {@code 2026-12-01}
     * @return the snapshot's ID in {@code raw.osm_extract}
     */
    public long osmExtract(String regionCode, String day, long runId) {
        Instant at = Instant.parse(day + "T21:00:00Z");
        URI url = URI.create("https://download.example.org/" + regionCode + "-" + day + ".osm.pbf");
        long id = new RawOsmRepository(jdbc).recordExtract(regionCode, url, "aaa", at, at, runId);
        jdbc.sql("""
                insert into staging.osm_extract (region_code, extract_id, source_run_id) values (:region, :id, :r)
                on conflict (region_code) do update set extract_id = excluded.extract_id
                """).param("region", regionCode).param("id", id).param("r", runId).update();
        return id;
    }

    /**
     * Stages an OpenStreetMap feature named {@code "OSM name " + featureId}, with no visit info.
     *
     * @param featureId such as {@code w123}
     * @param wkt       the shape as well-known text, or null for none
     */
    public void osmFeature(String featureId, String wkt, long extractId, long runId) {
        jdbc.sql("""
                insert into staging.osm_feature (feature_id, osm_type, osm_id, version, name, geom, extract_id,
                                                 source_run_id)
                values (:f, case left(:f, 1) when 'n' then 'node' when 'w' then 'way' else 'relation' end,
                        cast(substr(:f, 2) as bigint), 3, :name,
                        cast('SRID=4326;' || cast(:wkt as text) as geometry), :e, :r)
                """).param("f", featureId).param("name", "OSM name " + featureId).param("wkt", wkt)
                .param("e", extractId).param("r", runId).update();
    }

    /** Stages a shown link that an OpenStreetMap tag gave. {@code main} makes it the place's main feature. */
    public void osmLink(String qid, String featureId, boolean main, long runId) {
        osmLink(qid, featureId, main, null, runId);
    }

    /** Records what the name check of {@code enrich-osm} said about the place's main link. */
    public void visitCheck(String qid, String check) {
        int updated = jdbc.sql("update staging.osm_link set visit_check = :check where qid = :q and is_main")
                .param("check", check).param("q", qid).update();
        assertThat(updated).as("main links of %s", qid).isEqualTo(1);
    }

    /** Stages a link that is held back for being too far away. */
    public void heldBackOsmLink(String qid, String featureId, long runId) {
        osmLink(qid, featureId, false, "too_far", runId);
    }

    private void osmLink(String qid, String featureId, boolean main, String heldBackReason, long runId) {
        jdbc.sql("""
                insert into staging.osm_link (qid, feature_id, found_by, is_main, distance_m, held_back_reason,
                                              source_run_id)
                values (:q, :f, array['osm_tag'], :main, 12.5, :reason, :r)
                """).param("q", qid).param("f", featureId).param("main", main).param("reason", heldBackReason)
                .param("r", runId).update();
    }

    /** Sets {@code wikipedia_en_title} on a staged place or topic. */
    public void wikipediaTitle(String qid, String title) {
        jdbc.sql("update staging.place set wikipedia_en_title = :t where qid = :q")
                .param("t", title).param("q", qid).update();
        jdbc.sql("update staging.topic set wikipedia_en_title = :t where qid = :q")
                .param("t", title).param("q", qid).update();
    }

    /** Sets {@code image_file} on a staged place or topic. */
    public void imageFile(String qid, String file) {
        jdbc.sql("update staging.place set image_file = :f where qid = :q").param("f", file).param("q", qid).update();
        jdbc.sql("update staging.topic set image_file = :f where qid = :q").param("f", file).param("q", qid).update();
    }

    /** Stages a Wikipedia summary for {@code qid}; the extract is {@code "Extract " + qid + suffix}. */
    public void summary(String qid, String suffix, long runId) {
        jdbc.sql("""
                insert into staging.wikipedia_summary (qid, title, page_id, revision_id, extract, source_url,
                                                       license, source_run_id)
                values (:q, :t, 1, 42, :e, :u, 'CC-BY-SA-4.0', :r)
                """).param("q", qid).param("t", "Title " + qid).param("e", "Extract " + qid + suffix)
                .param("u", "https://en.wikipedia.org/wiki/Title_" + qid).param("r", runId).update();
    }

    /** Stages a Commons image for {@code qid} with the given license code, attribution required, artist set. */
    public void image(String qid, String licenseCode, long runId) {
        jdbc.sql("""
                insert into staging.item_image (qid, file_name, thumb_url, original_url, description_url,
                                                license_code, license_name, license_url, attribution_required,
                                                artist, credit, source_run_id)
                values (:q, :f, :thumb, :orig, :desc, :code, 'Some license', 'https://example.org/license',
                        true, 'Jane Doe', 'Own work', :r)
                """).param("q", qid).param("f", qid + ".jpg")
                .param("thumb", "https://upload.example.org/thumb/" + qid + ".jpg")
                .param("orig", "https://upload.example.org/" + qid + ".jpg")
                .param("desc", "https://commons.example.org/File:" + qid + ".jpg")
                .param("code", licenseCode).param("r", runId).update();
    }
}
