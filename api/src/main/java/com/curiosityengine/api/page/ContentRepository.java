package com.curiosityengine.api.page;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads what a page says about its own item, one query for each part. */
@Repository
class ContentRepository {

    private final JdbcClient jdbc;

    ContentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The item itself. {@code location} is null for a topic. */
    record Item(String qid, String kind, String label, String description, Location location, Source source,
            boolean suggested) {
    }

    Optional<Item> item(String qid) {
        return Optional.ofNullable(items(List.of(qid)).get(qid));
    }

    /** These items, each under its ID, in one query. An ID that the graph does not have has no entry. */
    Map<String, Item> items(Collection<String> qids) {
        return jdbc.sql("""
                        select qid, kind, label, description, license,
                               st_y(geog::geometry) as lat, st_x(geog::geometry) as lon,
                               exists (select from curated.suggestion s where s.qid = i.qid) as suggested
                        from curated.item i
                        where qid = any(:qids)
                        """)
                .param("qids", qids.toArray(String[]::new))
                .query((rs, row) -> new Item(
                        rs.getString("qid"),
                        rs.getString("kind"),
                        rs.getString("label"),
                        rs.getString("description"),
                        location(rs),
                        Sources.wikidata(rs.getString("qid"), rs.getString("license")),
                        rs.getBoolean("suggested")))
                .list()
                .stream()
                .collect(Collectors.toMap(Item::qid, Function.identity()));
    }

    Optional<Hook> hook(String qid) {
        return Optional.ofNullable(hooks(List.of(qid)).get(qid));
    }

    /** The hooks of these places, each under its place's ID, in one query. A place without one has no entry. */
    Map<String, Hook> hooks(Collection<String> qids) {
        return jdbc.sql("select qid, kind, text, source_url, license from curated.place_hook where qid = any(:qids)")
                .param("qids", qids.toArray(String[]::new))
                .query((rs, row) -> Map.entry(rs.getString("qid"), new Hook(
                        rs.getString("kind"),
                        rs.getString("text"),
                        Sources.hook(rs.getString("kind"), rs.getString("source_url"), rs.getString("license")))))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    Optional<Summary> summary(String qid) {
        return jdbc.sql("select extract, source_url, license from curated.item_summary where qid = :qid")
                .param("qid", qid)
                .query((rs, row) -> new Summary(
                        rs.getString("extract"),
                        Sources.wikipedia(rs.getString("source_url"), rs.getString("license"))))
                .optional();
    }

    Optional<Image> image(String qid) {
        return Optional.ofNullable(images(List.of(qid)).get(qid));
    }

    /** The pictures of these items, each under its item's ID, in one query. An item without one has no entry. */
    Map<String, Image> images(Collection<String> qids) {
        return jdbc.sql("""
                        select qid, thumb_url, original_url, artist, credit, attribution_required,
                               description_url, license_name, license_url
                        from curated.item_image
                        where qid = any(:qids)
                        """)
                .param("qids", qids.toArray(String[]::new))
                .query((rs, row) -> Map.entry(rs.getString("qid"), new Image(
                        rs.getString("thumb_url"),
                        rs.getString("original_url"),
                        rs.getString("artist"),
                        rs.getString("credit"),
                        rs.getBoolean("attribution_required"),
                        Sources.commons(rs.getString("description_url"), rs.getString("license_name"),
                                rs.getString("license_url")))))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Up to 3, best first. */
    List<Moment> music(String qid) {
        return jdbc.sql("""
                        select kind, text, artist_name, artist_qid, title, happened_on, happened_year,
                               source_url, license
                        from curated.music_moment
                        where qid = :qid
                        order by position
                        limit 3
                        """)
                .param("qid", qid)
                .query((rs, row) -> new Moment(
                        rs.getString("kind"),
                        rs.getString("text"),
                        rs.getString("artist_name"),
                        rs.getString("artist_qid"),
                        rs.getString("title"),
                        on(rs),
                        Sources.musicBrainz(rs.getString("source_url"), rs.getString("license"))))
                .list();
    }

    /** Up to 5, best first. */
    List<Book> books(String qid) {
        return jdbc.sql("""
                        select b.title, b.authors, b.first_publish_year, l.relation, b.source_url, b.license
                        from curated.book_link l
                        join curated.book b using (work_key)
                        where l.qid = :qid
                        order by l.position, l.work_key
                        limit 5
                        """)
                .param("qid", qid)
                .query((rs, row) -> new Book(
                        rs.getString("title"),
                        List.of((String[]) rs.getArray("authors").getArray()),
                        rs.getObject("first_publish_year", Integer.class),
                        rs.getString("relation"),
                        Sources.openLibrary(rs.getString("source_url"), rs.getString("license"))))
                .list();
    }

    private static Location location(ResultSet rs) throws SQLException {
        Double lat = rs.getObject("lat", Double.class);
        return lat == null ? null : new Location(lat, rs.getDouble("lon"));
    }

    private static String on(ResultSet rs) throws SQLException {
        LocalDate day = rs.getObject("happened_on", LocalDate.class);
        if (day != null) {
            return day.toString();
        }
        Integer year = rs.getObject("happened_year", Integer.class);
        return year == null ? null : year.toString();
    }
}
