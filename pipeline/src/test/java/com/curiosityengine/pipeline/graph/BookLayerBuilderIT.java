package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because the order of the builders' steps matters. */
class BookLayerBuilderIT extends PostgresTestBase {

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    private StagingFixtures fixtures;
    private long runId;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    @Test
    void copiesBooksOfCuratedItems() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        fixtures.person("Q100", runId);
        fixtures.link("Q1", "P138", "Q100");
        fixtures.book("OL1W", runId);
        fixtures.book("OL2W", runId);
        jdbc.sql("update staging.book set first_publish_year = null where work_key = 'OL2W'").update();
        fixtures.bookLink("Q1", "OL1W", "about_place", 1);
        fixtures.bookLink("Q2", "OL1W", "about_place", 2); // two towns share a book
        fixtures.bookLink("Q100", "OL2W", "written_by", 3);

        GraphStats stats = rebuild();

        assertThat(rows("""
                select concat_ws('|', work_key, title, array_to_string(authors, ','),
                                 coalesce(first_publish_year::text, '-'), source_url, license)
                from curated.book order by work_key""")).containsExactly(
                "OL1W|Book OL1W|Author of OL1W|1950|https://openlibrary.org/works/OL1W|none-named",
                "OL2W|Book OL2W|Author of OL2W|-|https://openlibrary.org/works/OL2W|none-named");
        assertThat(links()).containsExactly(
                "Q1|OL1W|about_place|1", "Q100|OL2W|written_by|3", "Q2|OL1W|about_place|2");
        assertThat(stats.edgesByType()).as("books make no edges").containsOnlyKeys("named_after");
        assertThat(stats.reasons()).isEqualTo(new ReasonStats(0, 0, 2, 1, 0, 0, 0));
    }

    @Test
    void bookWithoutACuratedItemIsLeftOut() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        place("Q3", 49.0);
        fixtures.topic("Q100", runId); // no place links to it, so it is not curated
        // Q2 is retired. Q3 used to be a place and is now a topic. Q1 used to be a topic and is now a place.
        fixtures.retire("Q2");
        fixtures.retire("Q3");
        fixtures.topic("Q3", runId);
        fixtures.link("Q1", "P361", "Q3");
        for (String book : List.of("OL1W", "OL2W", "OL3W", "OL4W", "OL5W")) {
            fixtures.book(book, runId);
        }
        fixtures.bookLink("Q100", "OL1W", "written_by", 1);
        fixtures.bookLink("Q2", "OL2W", "about_place", 1);
        fixtures.bookLink("Q3", "OL3W", "about_place", 1);
        fixtures.bookLink("Q1", "OL4W", "written_by", 1);
        fixtures.bookLink("Q1", "OL5W", "about_place", 2); // the one link that still fits
        fixtures.bookLink("Q100", "OL5W", "written_by", 2);

        rebuild();

        assertThat(rows("select kind from curated.item where qid = 'Q3'")).containsExactly("topic");
        assertThat(rows("select work_key from curated.book")).containsExactly("OL5W");
        assertThat(links()).containsExactly("Q1|OL5W|about_place|2");
    }

    @Test
    void placeNamedAfterAnAuthorHasNoBooks() {
        place("Q1", 47.0); // the school
        fixtures.person("Q100", runId);
        fixtures.link("Q1", "P138", "Q100");
        fixtures.book("OL1W", runId);
        fixtures.bookLink("Q100", "OL1W", "written_by", 1);

        rebuild();

        assertThat(links()).containsExactly("Q100|OL1W|written_by|1");
    }

    @Test
    void rebuildReplacesTheLayer() {
        place("Q1", 47.0);
        place("Q2", 48.0);
        fixtures.book("OL1W", runId);
        fixtures.book("OL2W", runId);
        fixtures.bookLink("Q1", "OL1W", "about_place", 1);
        fixtures.bookLink("Q2", "OL2W", "about_place", 1);
        rebuild();
        assertThat(links()).containsExactly("Q1|OL1W|about_place|1", "Q2|OL2W|about_place|1");

        jdbc.sql("update staging.book set title = 'Changed' where work_key = 'OL1W'").update();
        jdbc.sql("update staging.book_link set position = 2 where qid = 'Q1'").update();
        fixtures.retire("Q2");
        rebuild();

        assertThat(rows("select work_key || ' ' || title from curated.book")).containsExactly("OL1W Changed");
        assertThat(links()).containsExactly("Q1|OL1W|about_place|2");
    }

    @Test
    void tablesRejectRowsThatBreakTheRules() {
        place("Q1", 47.0);
        fixtures.book("OL1W", runId);
        fixtures.bookLink("Q1", "OL1W", "about_place", 1);
        rebuild();

        assertRejected("update curated.book set authors = '{}'", "book_has_an_author");
        assertRejected("update curated.book set license = 'CC0-1.0'", "book_license_none_named");
        assertRejected("update curated.book_link set relation = 'named_after'", "book_link_relation_known");
        assertRejected("update curated.book_link set position = 6", "book_link_position_in_range");
        assertRejected("update curated.book_link set qid = 'Q999'", "book_link_qid_fkey");
        assertRejected("update curated.book_link set work_key = 'OL9W'", "book_link_work_key_fkey");
        assertRejected("insert into curated.book_link select * from curated.book_link", "book_link_pkey");
    }

    private void assertRejected(String sql, String constraint) {
        assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql)
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(constraint);
    }

    /** Places with different latitudes are too far apart to be neighbors. */
    private void place(String qid, double lat) {
        fixtures.place(qid, lat, -122.3, runId);
    }

    private GraphStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId));
    }

    private List<String> links() {
        return rows("""
                select concat_ws('|', qid, work_key, relation, position) from curated.book_link
                order by qid collate "C", work_key""");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
