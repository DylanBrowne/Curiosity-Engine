package com.curiosityengine.pipeline.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.curiosityengine.pipeline.raw.RawEntityRepository;
import com.curiosityengine.pipeline.region.BoundingBox;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.staging.StagedPlaceRepository;
import com.curiosityengine.pipeline.staging.WikidataPlaceParser;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import com.curiosityengine.pipeline.wikidata.WikidataClient;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessResourceFailureException;

/** Failure paths that need a collaborator to break on cue, which a real database cannot do on demand. */
class IngestRegionJobTest {

    @Test
    void originalErrorSurvivesWhenRecordingTheFailureAlsoFails() {
        RegionCatalog regions = mock(RegionCatalog.class);
        when(regions.get("r")).thenReturn(new Region("r", "R", new BoundingBox(10, 10, 11, 11), 1, null, null, null));
        WikidataClient wikidata = mock(WikidataClient.class);
        UpstreamException upstream = new UpstreamException(URI.create("http://wdqs"), 503, "unavailable", null);
        when(wikidata.discover(any())).thenThrow(upstream);
        PipelineRunRepository runs = mock(PipelineRunRepository.class);
        when(runs.start(anyString(), anyString())).thenReturn(1L);
        DataAccessResourceFailureException dbDown = new DataAccessResourceFailureException("database down");
        doThrow(dbDown).when(runs).fail(anyLong(), any(), anyString());

        IngestRegionJob job = new IngestRegionJob(regions, wikidata, mock(RawEntityRepository.class),
                mock(WikidataPlaceParser.class), mock(StagedPlaceRepository.class), runs,
                mock(RawFetcher.class), mock(NeighborIngestStep.class));

        assertThatThrownBy(() -> job.run("r")).isSameAs(upstream).satisfies(e -> org.assertj.core.api.Assertions
                .assertThat(e.getSuppressed()).containsExactly(dbDown));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "null, 5, true",
            "5, null, true",
            "null, null, true",
            "7, 5, true",
            "5, 5, false",
            "5, 7, false" // Query Service lag: discovery is behind what we already hold
    })
    void needsFetch(Long discovered, Long stored, boolean expected) {
        assertThat(IngestRegionJob.needsFetch(discovered, stored)).isEqualTo(expected);
    }
}
