package com.curiosityengine.pipeline.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.enrich.EnrichJob;
import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The CLI dispatcher: argument handling, and the exit code of a blocked build-graph. */
class PipelineCommandIT extends PostgresTestBase {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("curiosity.regions.it-cli.display-name", () -> "it-cli");
        registry.add("curiosity.regions.it-cli.bounds.south", () -> "10");
        registry.add("curiosity.regions.it-cli.bounds.west", () -> "10");
        registry.add("curiosity.regions.it-cli.bounds.north", () -> "11");
        registry.add("curiosity.regions.it-cli.bounds.east", () -> "11");
        registry.add("curiosity.regions.it-cli.tile-degrees", () -> "1");
    }

    @Autowired IngestRegionJob job;
    @Autowired BuildGraphJob buildGraphJob;
    @Autowired EnrichJob enrichJob;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired RegionCatalog regions;

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private PipelineCommand command() {
        return new PipelineCommand(job, enrichJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private String errText() {
        return err.toString(StandardCharsets.UTF_8);
    }

    @Test
    void cliRejectsUnknownRegion() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest", "--region=atlantis"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("atlantis").contains("it-cli");
    }

    @Test
    void cliRequiresIngestCommandAndRegion() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void unknownCommandIsBadArguments() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("foo"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage: ingest --region=<code> | enrich [--accept-drop] | build-graph [--accept-drop]");
    }

    @Test
    void ingestRejectsUnknownOption() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest", "--region=it-cli", "--force"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void ingestRejectsBlankRegion() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest", "--region="));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void ingestRejectsRepeatedRegion() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest", "--region=it-cli", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void ingestRejectsExtraPositional() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("ingest", "foo", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void buildGraphRejectsUnknownOption() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("build-graph", "--force"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void buildGraphRejectsValueOnAcceptDrop() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("build-graph", "--accept-drop=yes"));

        assertThat(command.getExitCode()).isEqualTo(2);
    }

    @Test
    void blockedBuildExits1() {
        var fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        long run = runs.start("cli-it");
        for (int i = 0; i < 10; i++) {
            fixtures.place("Q" + (7000 + i), 47.0 + i * 0.01, -122.0, run);
        }
        PipelineCommand first = command();
        first.run(new DefaultApplicationArguments("build-graph"));
        assertThat(first.getExitCode()).isZero();
        for (int i = 0; i < 3; i++) {
            fixtures.retire("Q" + (7000 + i));
        }

        PipelineCommand blocked = command();
        blocked.run(new DefaultApplicationArguments("build-graph"));

        assertThat(blocked.getExitCode()).isEqualTo(1);

        PipelineCommand accepted = command();
        accepted.run(new DefaultApplicationArguments("build-graph", "--accept-drop"));

        assertThat(accepted.getExitCode()).isZero();
    }

    @Test
    void enrichWithUnknownOptionIsBadArguments() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("enrich", "--force"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void enrichAcceptDropWithValueIsBadArguments() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("enrich", "--accept-drop=yes"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
    }

    @Test
    void usageListsEnrich() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments());

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("enrich [--accept-drop]");
    }

    @Test
    void enrichBlockedExitsOne() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(false)).thenReturn(new EnrichResult(1L, false, List.of(
                new QualityCheckResult("summary_count_drop", Severity.BLOCKING, false,
                        "1200 of 3900 (31%) < 80%"),
                new QualityCheckResult("image_count_drop", Severity.BLOCKING, true, "ok")),
                RunCounts.ZERO));
        PipelineCommand command = new PipelineCommand(job, stub, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains(
                "Enrichment not written; blocked by: summary_count_drop (1200 of 3900 (31%) < 80%)")
                .doesNotContain("image_count_drop");
    }

    @Test
    void enrichAcceptDropIsPassedToTheJob() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(true)).thenReturn(new EnrichResult(2L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = new PipelineCommand(job, stub, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
    }

    @Test
    void enrichFailureExitsOne() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(false)).thenThrow(new IllegalStateException("boom"));
        PipelineCommand command = new PipelineCommand(job, stub, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Enrich failed: java.lang.IllegalStateException: boom");
    }
}
