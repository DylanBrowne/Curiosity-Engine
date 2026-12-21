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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.curiosityengine.pipeline.run.PipelineRunRepository;
import java.util.OptionalLong;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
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

    private BuildGraphJob jobWithPassingBuild() {
        when(runs.start("build-graph")).thenReturn(7L);
        when(runs.latestSucceededId("ingest-region")).thenReturn(OptionalLong.empty());
        when(jdbc.sql(anyString()).query(Integer.class).single()).thenReturn(0);
        when(txManager.getTransaction(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> new SimpleTransactionStatus());
        when(builder.rebuild(7L)).thenReturn(null);
        when(checks.run(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(new QualityCheckResult("summary", Severity.INFO, true, "ok")));
        return new BuildGraphJob(txManager, jdbc, builder, checks, checkResults, runs);
    }

    @Test
    void postCommitRecordingFailureSaysGraphWasPromoted() {
        BuildGraphJob job = jobWithPassingBuild();
        RuntimeException boom = new IllegalStateException("db gone");
        doThrow(boom).when(checkResults).saveAll(anyLong(), anyList());

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        verify(runs).fail(eq(7L), org.mockito.ArgumentMatchers.startsWith("graph promoted; recording results failed"));
        verify(runs, never()).succeed(anyLong());
    }

    @Test
    void buildRunsAtRepeatableRead() {
        BuildGraphJob job = jobWithPassingBuild();

        job.run(false);

        ArgumentCaptor<TransactionDefinition> defs = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(txManager, times(2)).getTransaction(defs.capture());
        assertThat(defs.getAllValues().get(0).getIsolationLevel())
                .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThat(defs.getAllValues().get(1).getIsolationLevel())
                .isEqualTo(TransactionDefinition.ISOLATION_DEFAULT);
    }

    @Test
    void recordingFailureIsSuppressedUnderOriginal() {
        when(runs.start("build-graph")).thenReturn(42L);
        when(runs.latestSucceededId("ingest-region")).thenReturn(OptionalLong.empty());
        when(jdbc.sql(anyString()).query(Integer.class).single()).thenReturn(0);
        DataIntegrityViolationException boom = new DataIntegrityViolationException("check violated");
        when(builder.rebuild(42L)).thenThrow(boom);
        IllegalStateException recording = new IllegalStateException("cannot record");
        doThrow(recording).when(runs).fail(eq(42L), anyString());
        BuildGraphJob job = new BuildGraphJob(txManager, jdbc, builder, checks, checkResults, runs);

        assertThatThrownBy(() -> job.run(false)).isSameAs(boom);

        assertThat(boom.getSuppressed()).containsExactly(recording);
    }
}
