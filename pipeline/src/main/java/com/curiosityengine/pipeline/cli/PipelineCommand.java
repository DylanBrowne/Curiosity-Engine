package com.curiosityengine.pipeline.cli;

import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.region.RegionCatalog;
import java.io.PrintStream;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The single command-line entry point: {@code ingest --region=<code>}. It routes on the one
 * non-option argument, so adding a command means adding a case to {@link #run}.
 *
 * <p>Exit codes: 0 success, 1 the run failed, 2 bad arguments (nothing was run). Distinct codes let
 * a scheduler tell "fix the command" apart from "retry later".
 */
@Component
@ConditionalOnProperty(name = "curiosity.cli.enabled", havingValue = "true", matchIfMissing = true)
public class PipelineCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int RUN_FAILED = 1;
    static final int BAD_ARGUMENTS = 2;
    private static final String USAGE = "Usage: ingest --region=<code>";

    private final IngestRegionJob ingestJob;
    private final RegionCatalog regions;
    private final PrintStream err;
    private int exitCode = OK;

    @Autowired
    public PipelineCommand(IngestRegionJob ingestJob, RegionCatalog regions) {
        this(ingestJob, regions, System.err);
    }

    PipelineCommand(IngestRegionJob ingestJob, RegionCatalog regions, PrintStream err) {
        this.ingestJob = ingestJob;
        this.regions = regions;
        this.err = err;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> commands = args.getNonOptionArgs();
        String command = commands.size() == 1 ? commands.getFirst() : "";
        switch (command) {
            case "ingest" -> ingest(args);
            default -> badArguments(USAGE);
        }
    }

    private void ingest(ApplicationArguments args) {
        List<String> region = args.getOptionValues("region");
        if (region == null || region.size() != 1 || region.getFirst().isBlank()) {
            badArguments(USAGE);
            return;
        }
        try {
            regions.get(region.getFirst());
        } catch (IllegalArgumentException unknown) {
            badArguments(unknown.getMessage());
            return;
        }
        try {
            ingestJob.run(region.getFirst());
            exitCode = OK;
        } catch (RuntimeException failed) {
            err.println("Ingest failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private void badArguments(String message) {
        err.println(message);
        exitCode = BAD_ARGUMENTS;
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
