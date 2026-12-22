package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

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

class RawWikipediaRepositoryIT extends PostgresTestBase {

    @Autowired RawWikipediaRepository raw;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    long runId;
    String title;

    @BeforeEach
    void setUp() {
        runId = runs.start("test", null);
        title = "Page " + UUID.randomUUID(); // unique per test: tests share one database
    }

    @Test
    void identicalPayloadNotStoredTwice() {
        FetchedPage page = page(title, 5);

        assertThat(raw.insertIfNew(page, runId)).isTrue();
        assertThat(raw.insertIfNew(page, runId)).isFalse();
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void newRevisionAddsRow() {
        raw.insertIfNew(page(title, 5), runId);

        assertThat(raw.insertIfNew(page(title, 6), runId)).isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void storesLicenseAndGeneratedRevision() {
        raw.insertIfNew(page(title, 5), runId);

        assertThat(jdbc.sql("select license from raw.wikipedia_page where title = :t")
                        .param("t", title).query(String.class).single())
                .isEqualTo("CC-BY-SA-4.0");
        assertThat(raw.latestRevisions(List.of(title))).containsOnly(entry(title, 5L));
    }

    @Test
    void latestPayloadPrefersHighestRevision() {
        raw.insertIfNew(page(title, 9), runId);
        raw.insertIfNew(page(title, 3), runId); // a late-stored older fetch must not win

        assertThat(raw.latestPayloads(List.of(title))).containsOnlyKeys(title);
        assertThat(raw.latestPayloads(List.of(title)).get(title)).contains("\"lastrevid\": 9");
        assertThat(raw.latestPayloads(List.of())).isEmpty();
    }

    @Test
    void latestRevisionsOmitsUnknownTitles() {
        raw.insertIfNew(page(title, 5), runId);

        assertThat(raw.latestRevisions(List.of(title, title + " unknown"))).containsOnlyKeys(title);
        assertThat(raw.latestRevisions(List.of())).isEmpty();
    }

    private int rowCount() {
        return jdbc.sql("select count(*) from raw.wikipedia_page where title = :t")
                .param("t", title).query(Integer.class).single();
    }

    private static FetchedPage page(String title, long revision) {
        return new FetchedPage(title, "https://en.wikipedia.org/w/api.php?titles=x",
                "{\"title\":\"" + title + "\",\"lastrevid\":" + revision + ",\"extract\":\"Hello\"}", Instant.now());
    }
}
