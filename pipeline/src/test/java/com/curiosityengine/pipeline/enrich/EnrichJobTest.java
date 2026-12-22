package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.curiosityengine.pipeline.graph.QualityCheckRepository;
import com.curiosityengine.pipeline.mediawiki.MediaWikiClient;
import com.curiosityengine.pipeline.raw.RawCommonsRepository;
import com.curiosityengine.pipeline.raw.RawWikipediaRepository;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The guard's failure path when recording it fails, which a real database cannot easily provoke. */
class EnrichJobTest {

    EnrichmentTargets targets = mock(EnrichmentTargets.class);
    MediaWikiClient mediaWiki = mock(MediaWikiClient.class);
    RawWikipediaRepository rawWikipedia = mock(RawWikipediaRepository.class);
    RawCommonsRepository rawCommons = mock(RawCommonsRepository.class);
    WikipediaSummaryParser summaryParser = mock(WikipediaSummaryParser.class);
    CommonsImageParser imageParser = mock(CommonsImageParser.class);
    StagedEnrichmentRepository staging = mock(StagedEnrichmentRepository.class);
    StagedPlaceRepository rejections = mock(StagedPlaceRepository.class);
    PipelineRunRepository runs = mock(PipelineRunRepository.class);
    QualityCheckRepository qualityChecks = mock(QualityCheckRepository.class);

    EnrichJob job = new EnrichJob(targets, mediaWiki, rawWikipedia, rawCommons, summaryParser, imageParser,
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
        verify(runs, org.mockito.Mockito.times(2)).fail(eq(9L), any(), startsWith("summary_count_drop: 0 of 1 (0%) < 80%"));
    }
}
