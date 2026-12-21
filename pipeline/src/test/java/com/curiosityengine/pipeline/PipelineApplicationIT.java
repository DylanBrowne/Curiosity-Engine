package com.curiosityengine.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class PipelineApplicationIT extends PostgresTestBase {

    @Autowired
    JdbcClient jdbc;

    @Test
    void contextLoadsAndFlywayRuns() {
        Integer applied = jdbc.sql("select count(*) from flyway_schema_history where success")
                .query(Integer.class)
                .single();
        assertThat(applied).isPositive();

        Integer schemas = jdbc.sql("""
                select count(*) from information_schema.schemata
                where schema_name in ('raw', 'staging', 'ops')""")
                .query(Integer.class)
                .single();
        assertThat(schemas).isEqualTo(3);
    }

    @Test
    void postgisIsAvailable() {
        String version = jdbc.sql("select postgis_version()").query(String.class).single();
        assertThat(version).isNotBlank();
    }
}
