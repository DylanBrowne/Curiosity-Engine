package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.raw.RawJsonStore.Table;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.ObjectMapper;

class RawJsonStoreIT extends PostgresTestBase {

    private static final Instant FIRST_FETCH = Instant.parse("2026-12-02T08:00:00Z");
    private static final Instant SECOND_FETCH = Instant.parse("2026-12-09T08:00:00Z");
    private static final Instant THIRD_FETCH = Instant.parse("2026-12-16T08:00:00Z");

    @Autowired RawJsonStore store;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper mapper;

    long runId;
    String key;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", null);
        key = UUID.randomUUID().toString(); // unique per test: tests share one database
    }

    @Test
    void sameContentInAnotherFieldOrderIsNotStoredAgain() {
        String first = """
                {"id": "a", "area": {"name": "Seattle", "type": "City"}}""";
        String reordered = """
                {"area": {"type": "City", "name": "Seattle"}, "id": "a"}""";

        assertThat(insert(Table.MUSICBRAINZ_VENUE, first, FIRST_FETCH)).isTrue();
        assertThat(insert(Table.MUSICBRAINZ_VENUE, reordered, SECOND_FETCH)).isFalse();

        assertThat(rowCount("raw.musicbrainz_venue")).isEqualTo(1);
    }

    @Test
    void changeAndChangeBackIsStoredThreeTimes() {
        assertThat(insert(Table.MUSICBRAINZ_VENUE, "{\"name\": \"Old\"}", FIRST_FETCH)).isTrue();
        assertThat(insert(Table.MUSICBRAINZ_VENUE, "{\"name\": \"New\"}", SECOND_FETCH)).isTrue();
        assertThat(insert(Table.MUSICBRAINZ_VENUE, "{\"name\": \"Old\"}", THIRD_FETCH)).isTrue();

        assertThat(rowCount("raw.musicbrainz_venue")).isEqualTo(3);
        assertThat(latestName(Table.MUSICBRAINZ_VENUE)).isEqualTo("Old");
    }

    @Test
    void arrayOrderIsKept() {
        assertThat(insert(Table.MUSICBRAINZ_RELEASE, "{\"credits\": [\"a\", \"b\"]}", FIRST_FETCH)).isTrue();
        assertThat(insert(Table.MUSICBRAINZ_RELEASE, "{\"credits\": [\"b\", \"a\"]}", SECOND_FETCH)).isTrue();

        assertThat(rowCount("raw.musicbrainz_release")).isEqualTo(2);
    }

    @Test
    void venuesAndReleasesAreKeptApartWithTheirProvenance() {
        insert(Table.MUSICBRAINZ_VENUE, "{\"name\": \"Venue\"}", FIRST_FETCH);
        insert(Table.MUSICBRAINZ_RELEASE, "{\"name\": \"Release\"}", FIRST_FETCH);

        assertThat(latestName(Table.MUSICBRAINZ_VENUE)).isEqualTo("Venue");
        assertThat(latestName(Table.MUSICBRAINZ_RELEASE)).isEqualTo("Release");
        for (String table : List.of("raw.musicbrainz_venue", "raw.musicbrainz_release")) {
            assertThat(jdbc.sql("""
                    select license || ' ' || source_url || ' ' || run_id || ' ' || (lastrevid is null)
                    from %s where key = :key""".formatted(table))
                    .param("key", key).query(String.class).single())
                    .isEqualTo("CC0-1.0 https://example.org/record " + runId + " true");
        }
    }

    @Test
    void openLibraryRowsSayThatNoLicenseIsNamed() {
        assertThat(insert(Table.OPENLIBRARY_RESULT, "{\"works\": []}", FIRST_FETCH)).isTrue();
        assertThat(insert(Table.OPENLIBRARY_RESULT, "{\"works\": []}", SECOND_FETCH)).isFalse();

        assertThat(jdbc.sql("select license from raw.openlibrary_result where key = :key")
                .param("key", key).query(String.class).single()).isEqualTo("none-named");
    }

    private boolean insert(Table table, String json, Instant fetchedAt) {
        return store.insertIfChanged(
                table, new FetchedJson(key, json, "https://example.org/record", fetchedAt), runId);
    }

    private String latestName(Table table) {
        return mapper.readTree(store.latestPayloads(table, List.of(key)).get(key)).path("name").asString();
    }

    private int rowCount(String table) {
        return jdbc.sql("select count(*) from %s where key = :key".formatted(table))
                .param("key", key).query(Integer.class).single();
    }
}
