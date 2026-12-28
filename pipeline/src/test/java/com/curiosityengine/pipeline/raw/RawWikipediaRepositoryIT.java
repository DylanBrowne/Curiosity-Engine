package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.curiosityengine.pipeline.mediawiki.FetchedPage;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository.Text;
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

        assertThat(raw.insertIfNew(Text.INTRODUCTION, page, runId)).isTrue();
        assertThat(raw.insertIfNew(Text.INTRODUCTION, page, runId)).isFalse();
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void newRevisionAddsRow() {
        raw.insertIfNew(Text.INTRODUCTION, page(title, 5), runId);

        assertThat(raw.insertIfNew(Text.INTRODUCTION, page(title, 6), runId)).isTrue();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void storesLicenseAndGeneratedRevision() {
        raw.insertIfNew(Text.INTRODUCTION, page(title, 5), runId);

        assertThat(jdbc.sql("select license from raw.wikipedia_page where title = :t")
                        .param("t", title).query(String.class).single())
                .isEqualTo("CC-BY-SA-4.0");
        assertThat(raw.latestRevisions(Text.INTRODUCTION, List.of(title))).containsOnly(entry(title, 5L));
    }

    @Test
    void latestPayloadPrefersHighestRevision() {
        raw.insertIfNew(Text.INTRODUCTION, page(title, 9), runId);
        raw.insertIfNew(Text.INTRODUCTION, page(title, 3), runId); // a late-stored older fetch must not win

        assertThat(raw.latestPayloads(Text.INTRODUCTION, List.of(title))).containsOnlyKeys(title);
        assertThat(raw.latestPayloads(Text.INTRODUCTION, List.of(title)).get(title)).contains("\"lastrevid\": 9");
        assertThat(raw.latestPayloads(Text.INTRODUCTION, List.of())).isEmpty();
    }

    @Test
    void latestRevisionsOmitsUnknownTitles() {
        raw.insertIfNew(Text.INTRODUCTION, page(title, 5), runId);

        assertThat(raw.latestRevisions(Text.INTRODUCTION, List.of(title, title + " unknown"))).containsOnlyKeys(title);
        assertThat(raw.latestRevisions(Text.INTRODUCTION, List.of())).isEmpty();
    }

    /** The same page is fetched twice, once with its introduction and once in full, often in different revisions. */
    @Test
    void introductionAndArticleOfATitleAreKeptApart() {
        raw.insertIfNew(Text.INTRODUCTION, page(title, 5), runId);

        assertThat(raw.latestRevisions(Text.ARTICLE, List.of(title))).isEmpty();
        assertThat(raw.insertIfNew(Text.ARTICLE, page(title, 6), runId)).isTrue();
        assertThat(raw.insertIfNew(Text.ARTICLE, page(title, 6), runId)).isFalse();

        assertThat(raw.latestRevisions(Text.INTRODUCTION, List.of(title))).containsOnly(entry(title, 5L));
        assertThat(raw.latestRevisions(Text.ARTICLE, List.of(title))).containsOnly(entry(title, 6L));
        assertThat(raw.latestPayloads(Text.ARTICLE, List.of(title)).get(title)).contains("\"lastrevid\": 6");
        assertThat(jdbc.sql("select license from raw.wikipedia_article where title = :t")
                .param("t", title).query(String.class).single()).isEqualTo("CC-BY-SA-4.0");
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
