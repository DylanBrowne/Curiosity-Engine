package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.api.support.ApiTestBase;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** What the database lets the API's user do. Read-only connections do not count: any session may switch that off. */
class DatabaseRightsIT extends ApiTestBase {

    private static final String[] READABLE = {"curated.item", "curated.item_summary", "curated.item_image",
            "curated.music_moment", "curated.book", "curated.book_link", "curated.place_hook", "curated.edge",
            "curated.suggestion", "curated.suggestion_exception", "curated.osm_link", "curated.osm_feature",
            "curated.osm_extract"};

    /**
     * Every schema but Postgres's own. Those give everybody some rights, and not all of them are harmless: one that
     * could write, the large object functions, has its own test.
     */
    private static final String OWN_SCHEMAS = "n.nspname not in ('pg_catalog', 'information_schema')"
            + " and n.nspname not like 'pg\\_toast%' and n.nspname not like 'pg\\_temp%'";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void readsExactlyTheseTables() {
        List<String> readable = jdbc.sql("""
                        select n.nspname || '.' || c.relname
                        from pg_class c join pg_namespace n on n.oid = c.relnamespace
                        where n.nspname in ('raw', 'staging', 'curated', 'ops') and c.relkind in ('r', 'p', 'v', 'm', 'f')
                          and (has_table_privilege(c.oid, 'select') or has_any_column_privilege(c.oid, 'select'))
                        """)
                .query(String.class)
                .list();

        assertThat(readable).containsExactlyInAnyOrder(READABLE);
    }

    @Test
    void canReadARowOfEachOfThem() {
        graph.clear();
        graph.place("Q1", "A place", 47.6, -122.3);
        graph.topic("Q2", "A person");
        graph.summary("Q1", "A summary.");
        graph.image("Q1");
        graph.musicMoment("Q1", 1, "Q2");
        graph.book("OL1W", "A book");
        graph.bookLink("Q1", "OL1W", "about_place", 1);
        graph.placeHook("Q1", "music", "A hook.");
        graph.edge("Q1", "Q2", "architect", "P84", null);
        graph.suggestion("Q1");
        graph.suggestionException("Q2");
        graph.osmFeature("n1", "https://example.org/");
        graph.osmLink("Q1", "n1", true, true);
        graph.osmExtract("test", Instant.parse("2026-01-01T00:00:00Z"));

        for (String table : READABLE) {
            assertThat(jdbc.sql("select count(*) from " + table).query(Integer.class).single())
                    .as(table)
                    .isPositive();
        }
        graph.clear();
    }

    @Test
    void hasNoOtherRight() {
        assertThat(names("""
                select n.nspname || '.' || c.relname
                from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where %s and c.relkind in ('r', 'p', 'v', 'm', 'f')
                  and (has_table_privilege(c.oid, 'insert, update, delete, truncate, references, trigger, maintain')
                       or has_any_column_privilege(c.oid, 'insert, update, references'))
                """.formatted(OWN_SCHEMAS))).as("tables it may change").isEmpty();
        assertThat(names("""
                select n.nspname || '.' || c.relname
                from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where %s and case when c.relkind = 'S' then has_sequence_privilege(c.oid, 'usage, update') end
                """.formatted(OWN_SCHEMAS))).as("sequences it may move").isEmpty();
        assertThat(names("select nspname from pg_namespace where has_schema_privilege(oid, 'create')"))
                .as("schemas it may create in")
                .isEmpty();
        assertThat(names("""
                select right_name from unnest(array['create', 'temporary']) as right_name
                where has_database_privilege(current_database(), right_name)
                """)).as("rights on the database").isEmpty();
        assertThat(jdbc.sql("""
                        select rolsuper or rolcreaterole or rolcreatedb or rolreplication or rolbypassrls
                        from pg_roles where rolname = current_user
                        """)
                .query(Boolean.class)
                .single()).as("special role attributes").isFalse();
        assertThat(names("""
                select r.rolname from pg_auth_members m
                join pg_roles r on r.oid = m.roleid
                join pg_roles me on me.oid = m.member
                where me.rolname = current_user
                """)).as("roles it is a member of").isEmpty();
    }

    @Test
    void switchingOffReadOnlyDoesNotHelp() throws SQLException {
        withReadOnlySwitchedOff(session ->
                assertDenied(session, "insert into curated.suggestion (qid) values ('Q1')"));
    }

    /** A large object is data that stays, outside every table. Postgres lets everybody create one unless told not to. */
    @Test
    void cannotStoreALargeObject() throws SQLException {
        withReadOnlySwitchedOff(session -> {
            assertDenied(session, "select lo_creat(-1)");
            assertDenied(session, "select lo_create(0)");
            assertDenied(session, "select lo_from_bytea(0, 'x'::bytea)");
        });
    }

    /** Runs on one session of the API's pool that has switched read-only mode off, as any session may. */
    private void withReadOnlySwitchedOff(Consumer<JdbcClient> test) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("set default_transaction_read_only = off");
            try {
                test.accept(JdbcClient.create(new SingleConnectionDataSource(connection, true)));
            } finally {
                // The connection goes back to the pool, where the other tests expect it as it was.
                statement.execute("reset default_transaction_read_only");
            }
        }
    }

    private static void assertDenied(JdbcClient session, String sql) {
        assertThatThrownBy(() -> session.sql(sql).query((row, number) -> 0).list())
                .as(sql)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    private List<String> names(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
