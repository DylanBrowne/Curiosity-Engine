package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** The failure path of the job, which a real database cannot easily provoke. */
class BuildGraphJobTest {

    GraphBuilder builder = mock(GraphBuilder.class);
    QualityChecks checks = mock(QualityChecks.class);
    QualityCheckRepository checkResults = mock(QualityCheckRepository.class);
    PipelineRunRepository runs = mock(PipelineRunRepository.class);
    JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

    @Test
    void unexpectedExceptionRecordsFailedSavesNoResultsAndRethrows() {
        when(runs.start("build-graph")).thenReturn(42L);
        when(runs.latestSucceededId("ingest-region")).thenReturn(OptionalLong.empty());
        when(jdbc.sql(anyString()).query(Integer.class).single()).thenReturn(0);
        DataIntegrityViolationException boom = new DataIntegrityViolationException("check violated");
        when(builder.rebuild(42L)).thenThrow(boom);
        BuildGraphJob job = new BuildGraphJob(txManager, jdbc, builder, checks, checkResults, runs);

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        verify(runs).fail(eq(42L), contains("check violated"));
        verify(checkResults, never()).saveAll(anyLong(), anyList());
        assertThat(boom.getSuppressed()).isEmpty();
    }
}
