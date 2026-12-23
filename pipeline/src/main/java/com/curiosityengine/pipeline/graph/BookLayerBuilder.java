package com.curiosityengine.pipeline.graph;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Copies the books of the towns and people of the graph from {@code staging} to {@code curated}. Books make no edges and
 * are never a main hook.
 *
 * <p>Like {@link GraphBuilder}, which calls it, it opens no transaction: it runs in that of the build.
 */
@Component
class BookLayerBuilder {

    /**
     * The staged links whose item is in the graph with the kind that the relation is about. An item can have changed
     * from place to topic, or back, since the last {@code enrich-books}.
     */
    private static final String CURRENT_LINKS = """
            staging.book_link l
            join curated.item i on i.qid = l.qid
                and i.kind = case l.relation when 'about_place' then 'place' when 'written_by' then 'topic' end
            """;

    private final JdbcClient jdbc;

    BookLayerBuilder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empties the tables. Call it before the items are deleted, because the links reference them. */
    void clear() {
        jdbc.sql("delete from curated.book_link").update(); // first: it references the books
        jdbc.sql("delete from curated.book").update();
    }

    /** Fills the empty tables. Call it after the items are inserted, because they decide what is copied. */
    void rebuild() {
        insertBooks();
        insertLinks();
    }

    /** Only books that get a link. */
    private void insertBooks() {
        jdbc.sql("""
                insert into curated.book (work_key, title, authors, first_publish_year, source_url, license)
                select b.work_key, b.title, b.authors, b.first_publish_year, b.source_url, b.license
                from staging.book b
                where b.work_key in (select l.work_key from %s)
                """.formatted(CURRENT_LINKS)).update();
    }

    private void insertLinks() {
        jdbc.sql("""
                insert into curated.book_link (qid, work_key, relation, position)
                select l.qid, l.work_key, l.relation, l.position
                from %s
                """.formatted(CURRENT_LINKS)).update();
    }
}
