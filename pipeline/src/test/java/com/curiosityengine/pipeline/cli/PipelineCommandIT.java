package com.curiosityengine.pipeline.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Argument handling of the CLI dispatcher. None of these cases reaches a job. */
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
    @Autowired RegionCatalog regions;

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private PipelineCommand command() {
        return new PipelineCommand(job, regions, new PrintStream(err, true, StandardCharsets.UTF_8));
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
        assertThat(errText()).contains("Usage: ingest --region=<code>");
    }
}
