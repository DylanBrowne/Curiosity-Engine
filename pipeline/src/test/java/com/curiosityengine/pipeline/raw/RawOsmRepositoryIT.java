package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class RawOsmRepositoryIT extends PostgresTestBase {

    private static final Instant SNAPSHOT = Instant.parse("2026-12-01T21:00:00Z");
    private static final Instant FIRST_FETCH = Instant.parse("2026-12-02T08:00:00Z");
    private static final Instant SECOND_FETCH = Instant.parse("2026-12-09T08:00:00Z");
    private static final Instant THIRD_FETCH = Instant.parse("2026-12-16T08:00:00Z");

    @Autowired RawOsmRepository raw;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;
    String region;
    long nodeId;
    String featureId;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", null);
        region = "test-" + UUID.randomUUID(); // unique per test: tests share one database
        nodeId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        featureId = "n" + nodeId;
    }

    @Test
    void sameContentIsStoredOnce() {
        URI url = url("261201");
        long extractId = extract(region, url);
        String payload = payload(2, -122.3);

        assertThat(raw.insertIfChanged(featureId, payload, extractId, url, FIRST_FETCH, runId)).isTrue();
        assertThat(raw.insertIfChanged(featureId, payload, extractId, url, SECOND_FETCH, runId)).isFalse();

        assertThat(rowCount()).isEqualTo(1);
        assertThat(jdbc.sql("""
                select lastrevid || ' ' || license || ' ' || extract_id || ' ' || source_url
                from raw.osm_feature where feature_id = :f""")
                .param("f", featureId).query(String.class).single())
                .isEqualTo("2 ODbL-1.0 " + extractId + " " + url);
    }

    @Test
    void movedOutlineWithSameVersionAddsARow() {
        URI url = url("261201");
        long extractId = extract(region, url);
        raw.insertIfChanged(featureId, payload(2, -122.3), extractId, url, FIRST_FETCH, runId);

        assertThat(raw.insertIfChanged(featureId, payload(2, -122.4), extractId, url, SECOND_FETCH, runId)).isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void changeAndChangeBackAddsThreeRows() {
        URI url = url("261201");
        long extractId = extract(region, url);

        assertThat(raw.insertIfChanged(featureId, payload(2, -122.3), extractId, url, FIRST_FETCH, runId)).isTrue();
        assertThat(raw.insertIfChanged(featureId, payload(2, -122.4), extractId, url, SECOND_FETCH, runId)).isTrue();
        assertThat(raw.insertIfChanged(featureId, payload(2, -122.3), extractId, url, THIRD_FETCH, runId)).isTrue();
        assertThat(rowCount()).isEqualTo(3);
    }

    @Test
    void recordExtractIsIdempotentPerRegion() {
        URI url = url("261201");
        long first = raw.recordExtract(region, url, "aaa", SNAPSHOT, FIRST_FETCH, runId);

        assertThat(raw.recordExtract(region, url, "aaa", SNAPSHOT, SECOND_FETCH, runId)).isEqualTo(first);
        assertThat(jdbc.sql("""
                select count(*) from raw.osm_extract
                where region_code = :r and fetched_at = :at and license = 'ODbL-1.0'""")
                .param("r", region).param("at", Timestamp.from(FIRST_FETCH))
                .query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void twoRegionsCanShareAnExtract() {
        URI url = url("261201");
        String otherRegion = region + "-other";

        assertThat(extract(otherRegion, url)).isNotEqualTo(extract(region, url));
    }

    @Test
    void otherExtractUrlsLeavesOutTheCurrentFile() {
        URI older = url("261101");
        URI old = url("261115");
        URI current = url("261201");
        raw.recordExtract(region, old, "bbb", SNAPSHOT, FIRST_FETCH, runId);
        raw.recordExtract(region, older, "aaa", SNAPSHOT, FIRST_FETCH, runId);
        raw.recordExtract(region, older, "aaa2", SNAPSHOT, SECOND_FETCH, runId);
        // The current URL was also published once with another checksum.
        raw.recordExtract(region, current, "ccc", SNAPSHOT, SECOND_FETCH, runId);
        long currentId = raw.recordExtract(region, current, "ddd", SNAPSHOT, THIRD_FETCH, runId);
        extract(region + "-other", url("261008"));

        assertThat(raw.otherExtractUrls(region, currentId)).containsExactly(older, old);
    }

    private long extract(String regionCode, URI url) {
        return raw.recordExtract(regionCode, url, "aaa", SNAPSHOT, FIRST_FETCH, runId);
    }

    private int rowCount() {
        return jdbc.sql("select count(*) from raw.osm_feature where feature_id = :f")
                .param("f", featureId).query(Integer.class).single();
    }

    private String payload(int version, double longitude) {
        return "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[" + longitude + ",47.6]},"
                + "\"properties\":{\"@type\":\"node\",\"@id\":" + nodeId + ",\"@version\":" + version
                + ",\"@timestamp\":1791452837,\"name\":\"Invented\"}}";
    }

    private static URI url(String date) {
        return URI.create("https://download.example.org/invented-" + date + ".osm.pbf");
    }
}
