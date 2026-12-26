package com.curiosityengine.api.support;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes a small curated graph for a test, one method for each table the API reads.
 *
 * <p>It has a connection of its own that may write, because the API's may not. A method takes only what a test is
 * likely to care about and fills the rest with values that the constraints accept. Add an item before the rows that
 * point to it.
 */
public final class GraphFixture {

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;

    GraphFixture(DataSource owner) {
        this.transaction = new TransactionTemplate(new DataSourceTransactionManager(owner));
        this.jdbc = JdbcClient.create(owner);
    }

    /** Empties everything this fixture writes, rows that point somewhere before the rows they point to. */
    public void clear() {
        for (String table : new String[] {"curated.item_summary", "curated.item_image", "curated.music_moment",
                "curated.book_link", "curated.book", "curated.place_hook", "curated.edge", "curated.suggestion",
                "curated.suggestion_exception", "curated.osm_link", "curated.osm_feature", "curated.osm_extract",
                "curated.item", "raw.osm_extract", "ops.pipeline_runs"}) {
            jdbc.sql("delete from " + table).update();
        }
    }

    /** Runs several of these methods as one change, as a build replaces the graph. */
    public void inOneTransaction(Runnable writes) {
        transaction.executeWithoutResult(status -> writes.run());
    }

    /** Runs while no query can read the suggestions, so that the API's runs out of time. */
    public void whileSuggestionsAreLocked(Runnable requests) {
        inOneTransaction(() -> {
            jdbc.sql("lock table curated.suggestion in access exclusive mode").update();
            requests.run();
        });
    }

    /** Runs while no query can read the items, so that the requests for a page wait in the middle of their work. */
    public void whileItemsAreLocked(Runnable requests) {
        inOneTransaction(() -> {
            jdbc.sql("lock table curated.item in access exclusive mode").update();
            requests.run();
        });
    }

    /** How many queries wait for a lock at this moment. */
    public int queriesWaitingForALock() {
        return jdbc.sql("select count(*) from pg_locks where not granted").query(Integer.class).single();
    }

    public void place(String qid, String label, double lat, double lon) {
        jdbc.sql("""
                        insert into curated.item (qid, kind, label, geog, license, source_run_id)
                        values (:qid, 'place', :label, ST_Point(:lon, :lat, 4326)::geography, 'CC0-1.0', :run)
                        """)
                .param("qid", qid)
                .param("label", label)
                .param("lat", lat)
                .param("lon", lon)
                .param("run", run())
                .update();
    }

    public void topic(String qid, String label) {
        jdbc.sql("""
                        insert into curated.item (qid, kind, label, license, source_run_id)
                        values (:qid, 'topic', :label, 'CC0-1.0', :run)
                        """)
                .param("qid", qid)
                .param("label", label)
                .param("run", run())
                .update();
    }

    /** Items are added without a description. */
    public void description(String qid, String description) {
        jdbc.sql("update curated.item set description = :description where qid = :qid")
                .param("qid", qid)
                .param("description", description)
                .update();
    }

    public void summary(String qid, String extract) {
        jdbc.sql("""
                        insert into curated.item_summary (qid, title, extract, source_url, revision_id, license)
                        values (:qid, 'A title', :extract, 'https://en.wikipedia.org/wiki/' || :qid, 1, 'CC-BY-SA-4.0')
                        """)
                .param("qid", qid)
                .param("extract", extract)
                .update();
    }

    public void image(String qid) {
        jdbc.sql("""
                        insert into curated.item_image (qid, file_name, thumb_url, original_url, description_url,
                                                        license_code, license_name, license_url,
                                                        attribution_required, artist, credit)
                        values (:qid, :qid || '.jpg', 'https://upload.wikimedia.org/thumb/' || :qid || '.jpg',
                                'https://upload.wikimedia.org/' || :qid || '.jpg',
                                'https://commons.wikimedia.org/wiki/File:' || :qid || '.jpg', 'cc-by-sa-4.0',
                                'CC BY-SA 4.0', 'https://creativecommons.org/licenses/by-sa/4.0/', true,
                                'A photographer', 'Own work')
                        """)
                .param("qid", qid)
                .update();
    }

    /** A release. {@code artistQid} is the artist's item, or null if the graph has none. */
    public void musicMoment(String qid, int position, String artistQid) {
        jdbc.sql("""
                        insert into curated.music_moment (qid, position, kind, artist_name, artist_mbid, artist_qid,
                                                          title, happened_year, text, source_url, license)
                        values (:qid, :position, 'release', 'An artist', '00000000-0000-0000-0000-000000000000',
                                :artistQid, 'A record', 1990, 'An artist made A record here.',
                                'https://musicbrainz.org/place/' || :qid, 'CC0-1.0')
                        """)
                .param("qid", qid)
                .param("position", position)
                .param("artistQid", artistQid)
                .update();
    }

    /** Changes when a moment happened: a single day, a year, or null for both if nobody knows. */
    public void musicMomentDate(String qid, int position, LocalDate on, Integer year) {
        jdbc.sql("""
                        update curated.music_moment set happened_on = :on, happened_year = :year
                        where qid = :qid and position = :position
                        """)
                .param("qid", qid)
                .param("position", position)
                .param("on", on)
                .param("year", year)
                .update();
    }

    /** Moments are added with the place's own page at MusicBrainz as their address. */
    public void musicMomentSource(String qid, int position, String sourceUrl) {
        jdbc.sql("update curated.music_moment set source_url = :url where qid = :qid and position = :position")
                .param("qid", qid)
                .param("position", position)
                .param("url", sourceUrl)
                .update();
    }

    public void book(String workKey, String title) {
        jdbc.sql("""
                        insert into curated.book (work_key, title, authors, first_publish_year, source_url, license)
                        values (:workKey, :title, array['An author'], 1990,
                                'https://openlibrary.org/works/' || :workKey, 'none-named')
                        """)
                .param("workKey", workKey)
                .param("title", title)
                .update();
    }

    /** {@code relation} is {@code about_place} or {@code written_by}. */
    public void bookLink(String qid, String workKey, String relation, int position) {
        jdbc.sql("""
                        insert into curated.book_link (qid, work_key, relation, position)
                        values (:qid, :workKey, :relation, :position)
                        """)
                .param("qid", qid)
                .param("workKey", workKey)
                .param("relation", relation)
                .param("position", position)
                .update();
    }

    /** {@code kind} is {@code music}, {@code history} or {@code written}; the license follows from it. */
    public void placeHook(String qid, String kind, String text) {
        jdbc.sql("""
                        insert into curated.place_hook (qid, kind, text, source_url, license)
                        values (:qid, :kind, :text, 'https://example.org/' || :qid,
                                case :kind when 'music' then 'CC0-1.0' else 'CC-BY-SA-4.0' end)
                        """)
                .param("qid", qid)
                .param("kind", kind)
                .param("text", text)
                .update();
    }

    /** {@code property} is the Wikidata property, and null for an edge that comes from none. */
    public void edge(String srcQid, String dstQid, String edgeType, String property, Double distanceM) {
        jdbc.sql("""
                        insert into curated.edge (src_qid, dst_qid, edge_type, property, distance_m)
                        values (:src, :dst, :edgeType, :property, :distance)
                        """)
                .param("src", srcQid)
                .param("dst", dstQid)
                .param("edgeType", edgeType)
                .param("property", property)
                .param("distance", distanceM)
                .update();
    }

    public void suggestion(String qid) {
        suggestion(qid, false);
    }

    public void suggestion(String qid, boolean hasHook) {
        jdbc.sql("insert into curated.suggestion (qid, has_hook) values (:qid, :hasHook)")
                .param("qid", qid)
                .param("hasHook", hasHook)
                .update();
    }

    public void suggestionException(String qid) {
        jdbc.sql("insert into curated.suggestion_exception (qid) values (:qid)").param("qid", qid).update();
    }

    /** {@code featureId} is n, w or r and a number, such as {@code n1}. {@code website} may be null. */
    public void osmFeature(String featureId, String website) {
        String type = switch (featureId.charAt(0)) {
            case 'n' -> "node";
            case 'w' -> "way";
            default -> "relation";
        };
        long osmId = Long.parseLong(featureId.substring(1));
        jdbc.sql("""
                        insert into curated.osm_feature (feature_id, osm_type, osm_id, osm_url, version, name,
                                                         opening_hours, website, wheelchair, addr_housenumber,
                                                         addr_street, addr_city, addr_state, addr_postcode, extract_id)
                        values (:featureId, :type, :osmId, :url, 1, 'A name', 'Mo-Su 09:00-17:00', :website, 'yes',
                                '1', 'Main Street', 'Seattle', 'WA', '98101', :extract)
                        """)
                .param("featureId", featureId)
                .param("type", type)
                .param("osmId", osmId)
                .param("url", "https://www.openstreetmap.org/" + type + "/" + osmId)
                .param("website", website)
                .param("extract", rawExtract())
                .update();
    }

    /**
     * Changes one text column of a feature, such as {@code addr_street}; {@code value} may be null. The column name
     * goes into the statement as it is, so it must come from a test and never from data.
     */
    public void osmValue(String featureId, String column, String value) {
        jdbc.sql("update curated.osm_feature set " + column + " = :value where feature_id = :featureId")
                .param("featureId", featureId)
                .param("value", value)
                .update();
    }

    /** {@code showVisit} may be true only for the main link. */
    public void osmLink(String qid, String featureId, boolean main, boolean showVisit) {
        jdbc.sql("""
                        insert into curated.osm_link (qid, feature_id, found_by, is_main, show_visit)
                        values (:qid, :featureId, array['osm_tag'], :main, :showVisit)
                        """)
                .param("qid", qid)
                .param("featureId", featureId)
                .param("main", main)
                .param("showVisit", showVisit)
                .update();
    }

    public void osmExtract(String regionCode, Instant snapshotAt) {
        jdbc.sql("""
                        insert into curated.osm_extract (region_code, extract_id, source_url, snapshot_at)
                        values (:region, :extract, 'https://download.geofabrik.de/test.osm.pbf', :snapshotAt)
                        """)
                .param("region", regionCode)
                .param("extract", rawExtract())
                .param("snapshotAt", snapshotAt.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Extracts are added with one and the same address. */
    public void osmExtractUrl(String regionCode, String sourceUrl) {
        jdbc.sql("update curated.osm_extract set source_url = :url where region_code = :region")
                .param("region", regionCode)
                .param("url", sourceUrl)
                .update();
    }

    /** Every item names the run that built it. One run serves them all. */
    private long run() {
        return jdbc.sql("select id from ops.pipeline_runs limit 1")
                .query(Long.class)
                .optional()
                .orElseGet(() -> jdbc.sql("""
                                insert into ops.pipeline_runs (job_name, region_code, status)
                                values ('test', 'test', 'SUCCEEDED')
                                returning id
                                """)
                        .query(Long.class)
                        .single());
    }

    /** OpenStreetMap rows name the file they were read from. One file serves them all. */
    private long rawExtract() {
        return jdbc.sql("select id from raw.osm_extract limit 1")
                .query(Long.class)
                .optional()
                .orElseGet(() -> jdbc.sql("""
                                insert into raw.osm_extract (region_code, source_url, md5, snapshot_at, fetched_at,
                                                             run_id)
                                values ('test', 'https://download.geofabrik.de/test.osm.pbf', 'test', now(), now(),
                                        :run)
                                returning id
                                """)
                        .param("run", run())
                        .query(Long.class)
                        .single());
    }
}
