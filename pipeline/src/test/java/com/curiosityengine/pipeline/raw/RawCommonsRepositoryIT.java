package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class RawCommonsRepositoryIT extends PostgresTestBase {

    @Autowired RawCommonsRepository raw;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;
    String fileName;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", null);
        fileName = "File " + UUID.randomUUID() + ".jpg"; // unique per test: tests share one database
    }

    @Test
    void identicalPayloadNotStoredTwice() {
        FetchedPage file = file(fileName, 5, "cc-by-sa-4.0");

        assertThat(raw.insertIfNew(file, runId)).isTrue();
        assertThat(raw.insertIfNew(file, runId)).isFalse();
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void newRevisionAddsRow() {
        raw.insertIfNew(file(fileName, 5, "cc-by-sa-4.0"), runId);

        assertThat(raw.insertIfNew(file(fileName, 6, "cc-by-sa-4.0"), runId)).isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void touchedOnlyChangeNotStoredTwice() {
        assertThat(raw.insertIfNew(touchedFile(fileName, "2026-09-30T13:41:15Z", "cc-by-sa-4.0"), runId)).isTrue();

        // page_touched moves on purges and template cascades without any change we would display.
        assertThat(raw.insertIfNew(touchedFile(fileName, "2026-12-01T08:00:00Z", "cc-by-sa-4.0"), runId)).isFalse();
        assertThat(rowCount()).isEqualTo(1);
        // The payload is still stored exactly as received, touched included.
        assertThat(raw.latestPayloads(List.of(fileName)).get(fileName)).contains("\"touched\": \"2026-09-30T13:41:15Z\"");
    }

    @Test
    void extmetadataChangeWithSameRevisionAddsRow() {
        raw.insertIfNew(touchedFile(fileName, "2026-09-30T13:41:15Z", "cc-by-sa-4.0"), runId);

        assertThat(raw.insertIfNew(touchedFile(fileName, "2026-12-01T08:00:00Z", "cc-by-4.0"), runId)).isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void latestPayloadPrefersHighestRevision() {
        raw.insertIfNew(file(fileName, 9, "cc-by-sa-4.0"), runId);
        raw.insertIfNew(file(fileName, 3, "cc-by-sa-4.0"), runId);

        assertThat(raw.latestPayloads(List.of(fileName))).containsOnlyKeys(fileName);
        assertThat(raw.latestPayloads(List.of(fileName)).get(fileName)).contains("\"lastrevid\": 9");
        assertThat(raw.latestPayloads(List.of())).isEmpty();
    }

    @Test
    void commonsLicenseColumnFromExtmetadata() {
        raw.insertIfNew(file(fileName, 5, "CC-BY-SA-3.0-de"), runId);

        assertThat(license()).isEqualTo("CC-BY-SA-3.0-de");
    }

    @Test
    void missingFileStoredWithNullLicense() {
        FetchedPage missing = new FetchedPage(fileName, "https://commons.wikimedia.org/w/api.php?titles=x",
                "{\"title\":\"File:" + fileName + "\",\"missing\":true}", Instant.now());

        assertThat(raw.insertIfNew(missing, runId)).isTrue();
        assertThat(license()).isNull();
        assertThat(raw.latestPayloads(List.of(fileName))).containsOnlyKeys(fileName);
    }

    private String license() {
        return jdbc.sql("select license from raw.commons_file where file_name = :f")
                .param("f", fileName).query(String.class).optional().orElse(null);
    }

    private int rowCount() {
        return jdbc.sql("select count(*) from raw.commons_file where file_name = :f")
                .param("f", fileName).query(Integer.class).single();
    }

    private static FetchedPage touchedFile(String name, String touched, String license) {
        return new FetchedPage(name, "https://commons.wikimedia.org/w/api.php?titles=x",
                "{\"title\":\"File:" + name + "\",\"imageinfo\":[{\"extmetadata\":{\"License\":{\"value\":\""
                        + license + "\"}}}],\"touched\":\"" + touched + "\",\"lastrevid\":7}",
                Instant.now());
    }

    private static FetchedPage file(String name, long revision, String license) {
        return new FetchedPage(name, "https://commons.wikimedia.org/w/api.php?titles=x",
                "{\"title\":\"File:" + name + "\",\"lastrevid\":" + revision
                        + ",\"imageinfo\":[{\"extmetadata\":{\"License\":{\"value\":\"" + license + "\"}}}]}",
                Instant.now());
    }
}
