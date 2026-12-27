package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.curiosityengine.pipeline.graph.ArticleNeeds;
import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.mediawiki.CommonsBatch;
import com.curiosityengine.pipeline.mediawiki.MediaWikiClient;
import com.curiosityengine.pipeline.raw.RawCommonsRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository.Text;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Failure paths a real database cannot easily provoke: a failing guard record, a failing write. */
class EnrichJobTest {

    EnrichmentTargets targets = mock(EnrichmentTargets.class);
    ArticleNeeds articleNeeds = mock(ArticleNeeds.class);
    MediaWikiClient mediaWiki = mock(MediaWikiClient.class);
    RawWikipediaRepository rawWikipedia = mock(RawWikipediaRepository.class);
    RawCommonsRepository rawCommons = mock(RawCommonsRepository.class);
    WikipediaSummaryParser summaryParser = mock(WikipediaSummaryParser.class);
    CommonsImageParser imageParser = mock(CommonsImageParser.class);
    StagedEnrichmentRepository staging = mock(StagedEnrichmentRepository.class);
    StagedPlaceRepository rejections = mock(StagedPlaceRepository.class);
    PipelineRunRepository runs = mock(PipelineRunRepository.class);
    QualityCheckRepository qualityChecks = mock(QualityCheckRepository.class);

    EnrichJob job = new EnrichJob(targets, articleNeeds, mediaWiki, rawWikipedia, rawCommons, summaryParser, imageParser,
            staging, rejections, runs, qualityChecks);

    @Test
    void guardMessageSurvivesWhenRecordingARejectionFails() {
        // One summary staged now; its page has vanished upstream, so the run would stage none.
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        when(targets.wikipedia()).thenReturn(List.of(new Target("Q1", "Gone")));
        when(targets.images()).thenReturn(List.of());
        when(mediaWiki.wikipediaRevisions(any())).thenReturn(Map.of());
        when(staging.summaryCount()).thenReturn(1);
        when(staging.imageCount()).thenReturn(0);
        RuntimeException boom = new IllegalStateException("db gone");
        doThrow(boom).when(rejections).recordRejection(anyLong(), anyString(), anyString(), anyString());

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        verify(runs).fail(eq(9L), any(), startsWith("summary_count_drop: 0 of 1 (0%) < 80%"));
        verify(runs, never()).succeed(anyLong(), any());
        verify(staging, never()).upsertSummary(anyString(), any(), anyLong());
        verify(staging, never()).upsertImage(anyString(), any(), anyLong());
        verify(staging, never()).deleteSummaries(anyCollection());
        verify(staging, never()).deleteImages(anyCollection());
        verify(staging, never()).deleteSummariesNotIn(anyCollection());
        verify(staging, never()).deleteImagesNotIn(anyCollection());
    }

    @Test
    void guardMessageStaysFirstWhenRecordingTheChecksFails() {
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        when(targets.wikipedia()).thenReturn(List.of(new Target("Q1", "Gone")));
        when(targets.images()).thenReturn(List.of());
        when(mediaWiki.wikipediaRevisions(any())).thenReturn(Map.of());
        when(staging.summaryCount()).thenReturn(1);
        RuntimeException databaseDown = new IllegalStateException("database down");
        doThrow(databaseDown).when(qualityChecks).saveAll(anyLong(), any());

        assertThatThrownBy(() -> job.run(false)).isSameAs(databaseDown);

        verify(runs).fail(eq(9L), any(), eq("summary_count_drop: 0 of 1 (0%) < 80%; then " + databaseDown));
    }

    @Test
    void guardMessageSurvivesWhenMarkingTheRunFailedFailsOnce() {
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        when(targets.wikipedia()).thenReturn(List.of(new Target("Q1", "Gone")));
        when(targets.images()).thenReturn(List.of());
        when(mediaWiki.wikipediaRevisions(any())).thenReturn(Map.of());
        when(staging.summaryCount()).thenReturn(1);
        RuntimeException boom = new IllegalStateException("blip");
        doThrow(boom).doNothing().when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        // Both attempts, the guard's own and the catch-all retry, carry the guard message first.
        verify(runs, times(2)).fail(eq(9L), any(), startsWith("summary_count_drop: 0 of 1 (0%) < 80%"));
    }

    @Test
    void firstErrorSurvivesWhenAStoppedRunCannotBeRecordedAtAll() {
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        when(targets.wikipedia()).thenReturn(List.of(new Target("Q1", "Gone")));
        when(targets.images()).thenReturn(List.of());
        when(mediaWiki.wikipediaRevisions(any())).thenReturn(Map.of());
        when(staging.summaryCount()).thenReturn(1);
        RuntimeException first = new IllegalStateException("database down");
        RuntimeException second = new IllegalStateException("still down");
        doThrow(first, second).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(false)).isSameAs(first).hasSuppressedException(second);
    }

    @Test
    void runIsFailedWhenRecordingItsSuccessFails() {
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        RuntimeException databaseDown = new IllegalStateException("database down");
        doThrow(databaseDown).when(runs).succeed(anyLong(), any());

        assertThatThrownBy(() -> job.run(false)).isSameAs(databaseDown);

        verify(runs).fail(eq(9L), any(), eq(databaseDown.toString()));
    }

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        RuntimeException failure = new IllegalStateException("no targets table");
        when(targets.wikipedia()).thenThrow(failure);
        RuntimeException databaseDown = new IllegalStateException("database down");
        doThrow(databaseDown).when(runs).fail(anyLong(), any(), anyString());

        assertThatThrownBy(() -> job.run(false)).isSameAs(failure).hasSuppressedException(databaseDown);
    }

    @Test
    void failureMidWriteMarksRunFailedWithCountsSoFarAndStopsWriting() {
        // Both pages are already in raw at their current revision, so nothing is fetched.
        when(runs.start(EnrichJob.JOB_NAME)).thenReturn(9L);
        when(targets.wikipedia()).thenReturn(List.of(new Target("Q1", "Needle")));
        when(targets.images()).thenReturn(List.of(new Target("Q1", "A.jpg")));
        when(mediaWiki.wikipediaRevisions(any())).thenReturn(Map.of("Needle", 5L));
        when(rawWikipedia.latestRevisions(eq(Text.INTRODUCTION), any())).thenReturn(Map.of("Needle", 5L));
        when(mediaWiki.commonsFiles(any())).thenReturn(new CommonsBatch(List.of(), Set.of()));
        when(rawWikipedia.latestPayloads(eq(Text.INTRODUCTION), any())).thenReturn(Map.of("Needle", "{}"));
        when(rawCommons.latestPayloads(any())).thenReturn(Map.of("A.jpg", "{}"));
        when(summaryParser.parse("{}", "Q1")).thenReturn(new EnrichParse.Parsed<>(
                new WikipediaSummary("Needle", 1, 5, "Text.", "https://x", "CC-BY-SA-4.0")));
        when(imageParser.parse("A.jpg", "{}")).thenReturn(new EnrichParse.Parsed<>(
                new ItemImage("A.jpg", "https://t", "https://o", "https://d", "pd", null, null, false, null, null)));
        when(staging.upsertSummary(anyString(), any(), anyLong())).thenReturn(true);
        RuntimeException boom = new IllegalStateException("disk full");
        doThrow(boom).when(staging).upsertImage(anyString(), any(), anyLong());

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        // The summary written before the failure is counted; the error is the exception itself.
        verify(runs).fail(eq(9L), argThat(counts -> counts.enriched() == 1),
                eq("java.lang.IllegalStateException: disk full"));
        verify(runs, never()).succeed(anyLong(), any());
        // Nothing after the failed step runs: no image deletes, no removal of non-targets.
        verify(staging, never()).deleteImages(anyCollection());
        verify(staging, never()).deleteSummariesNotIn(anyCollection());
        verify(staging, never()).deleteImagesNotIn(anyCollection());
    }
}
