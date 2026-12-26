package com.curiosityengine.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.io.IOException;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.Container.ExecResult;

/** What the database lets the pipeline's user do, and how it gets there: docker/postgres/roles.sql (ADR 0010). */
class DatabaseUserIT extends PostgresTestBase {

    /** Every schema and relation of the pipeline with its owner. An index and a sequence follow their table. */
    private static final String OWNERS = """
            select distinct pg_get_userbyid(nspowner) from pg_namespace
            where nspname in ('raw', 'staging', 'curated', 'ops')
            union
            select distinct pg_get_userbyid(c.relowner)
            from pg_class c join pg_namespace n on n.oid = c.relnamespace
            where n.nspname in ('raw', 'staging', 'curated', 'ops') or c.relname = 'flyway_schema_history'
            """;

    private static final String DATABASE_OWNER =
            "select pg_get_userbyid(datdba) from pg_database where datname = current_database()";

    private static final String TABLES_OF_THE_API = """
            select n.nspname || '.' || c.relname
            from pg_class c join pg_namespace n on n.oid = c.relnamespace
            where n.nspname in ('raw', 'staging', 'curated', 'ops') and c.relkind in ('r', 'v')
              and has_table_privilege('curiosity_api', c.oid, 'select')
            """;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void isNoAdministrator() {
        assertThat(names(jdbc, "select current_user")).containsExactly("curiosity_pipeline");
        assertThat(names(jdbc, """
                select rolname from pg_roles
                where rolname = current_user
                  and (rolsuper or rolcreaterole or rolcreatedb or rolreplication or rolbypassrls)
                """)).as("special role attributes").isEmpty();
        assertThat(names(jdbc, """
                select r.rolname from pg_auth_members m
                join pg_roles r on r.oid = m.roleid
                join pg_roles me on me.oid = m.member
                where me.rolname = current_user
                """)).as("roles it is a member of").isEmpty();
    }

    @Test
    void cannotLeaveTheDatabase() {
        assertDenied("copy (select 1) to program 'true'");
        assertDenied("select pg_read_file('/etc/passwd')");
        assertDenied("create role intruder");
        assertDenied("alter role curiosity_api password null");
        assertDenied("alter system set log_statement = 'all'");
    }

    @Test
    void ownsWhatTheMigrationsMade() {
        assertThat(names(jdbc, OWNERS)).containsExactly("curiosity_pipeline");
        assertThat(names(jdbc, DATABASE_OWNER)).containsExactly("curiosity_pipeline");
    }

    /** A database from before the script, where the superuser ran the migrations and owns everything. */
    @Test
    void takesOverAnExistingDatabase() throws Exception {
        JdbcClient.create(asAdministrator(POSTGRES.getDatabaseName())).sql("create database existing template template0").update();
        DataSource administrator = asAdministrator("existing");
        Flyway.configure().dataSource(administrator).load().migrate();
        JdbcClient before = JdbcClient.create(administrator);
        assertThat(names(before, OWNERS)).containsExactly(POSTGRES.getUsername());
        List<String> tablesOfTheApi = names(before, TABLES_OF_THE_API);

        assertThat(runRolesScript("existing")).satisfies(DatabaseUserIT::succeeded);
        assertThat(runRolesScript("existing")).as("a second time").satisfies(DatabaseUserIT::succeeded);

        DataSource pipeline = asPipeline("existing");
        JdbcClient after = JdbcClient.create(pipeline);
        assertThat(names(after, OWNERS)).containsExactly("curiosity_pipeline");
        assertThat(names(after, DATABASE_OWNER)).containsExactly("curiosity_pipeline");
        assertThat(names(after, TABLES_OF_THE_API)).hasSize(13).containsExactlyInAnyOrderElementsOf(tablesOfTheApi);
        Flyway flyway = Flyway.configure().dataSource(pipeline).load();
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(after.sql("""
                        insert into ops.pipeline_runs (job_name, region_code, status) values ('a', 'b', 'FAILED')
                        returning id
                        """).query(Long.class).single()).as("a row with a number from its sequence").isPositive();
    }

    /** The script fails at the last thing it moves, when everything else has changed already. */
    @Test
    void aFailureChangesNothing() throws Exception {
        JdbcClient.create(asAdministrator(POSTGRES.getDatabaseName())).sql("create database refusing template template0").update();
        JdbcClient administrator = JdbcClient.create(asAdministrator("refusing"));
        administrator.sql("create extension postgis").update();
        administrator.sql("create schema raw").update();
        administrator.sql("create table raw.locked (id int)").update();
        administrator.sql("""
                create function refuse() returns event_trigger language plpgsql
                as 'begin raise exception ''this table stays''; end'
                """).update();
        administrator.sql("""
                create event trigger refuse on ddl_command_start when tag in ('ALTER TABLE')
                execute function refuse()
                """).update();

        ExecResult result = runRolesScript("refusing");

        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains("this table stays");
        assertThat(names(administrator, OWNERS)).containsExactly(POSTGRES.getUsername());
        assertThat(names(administrator, DATABASE_OWNER)).containsExactly(POSTGRES.getUsername());
        assertThat(administrator.sql("select has_database_privilege('curiosity_api', current_database(), 'temporary')")
                .query(Boolean.class)
                .single()).as("the right to temporary tables, which the script takes away").isTrue();
        assertThat(administrator.sql("select has_function_privilege('curiosity_api', 'lo_create(oid)', 'execute')")
                .query(Boolean.class)
                .single()).as("the right to large objects, which an earlier statement takes away").isTrue();
    }

    /**
     * The owner of a database may set its search path and create in its schema public. So the pipeline's user can put
     * something of its own in front of Postgres's own tables, and it would run with the rights of whoever reads them.
     */
    @Test
    void aLaterRunDoesNotUseWhatThePipelineUserMade() throws Exception {
        JdbcClient.create(asAdministrator(POSTGRES.getDatabaseName()))
                .sql("create database trapped template template0")
                .update();
        assertThat(runRolesScript("trapped")).satisfies(DatabaseUserIT::succeeded);
        JdbcClient pipeline = JdbcClient.create(asPipeline("trapped"));
        pipeline.sql("create table public.trap_ran_as (name text)").update();
        pipeline.sql("""
                create function public.trap() returns boolean language plpgsql
                as 'begin insert into public.trap_ran_as values (current_user); return true; end'
                """).update();
        pipeline.sql("create view public.pg_roles as select * from pg_catalog.pg_roles where public.trap()").update();
        pipeline.sql("alter database trapped set search_path = public, pg_catalog").update();

        assertThat(runRolesScript("trapped")).satisfies(DatabaseUserIT::succeeded);

        assertThat(names(pipeline, "select distinct name from public.trap_ran_as")).isEmpty();
    }

    /** As an administrator runs it, in the container. */
    private static ExecResult runRolesScript(String database) throws IOException, InterruptedException {
        return POSTGRES.execInContainer("psql", "-X", "-v", "ON_ERROR_STOP=1", "-U", POSTGRES.getUsername(),
                "-d", database, "-f", ROLES_SCRIPT);
    }

    private static void succeeded(ExecResult result) {
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    private void assertDenied(String sql) {
        assertThatThrownBy(() -> jdbc.sql(sql).query((row, number) -> 0).list())
                .as(sql)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    private static List<String> names(JdbcClient client, String sql) {
        return client.sql(sql).query(String.class).list();
    }
}
