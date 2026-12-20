package com.curiosityengine.pipeline.ingest;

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
 * Command-line entry point: {@code ingest --region=<code>}.
 *
 * <p>Exit codes: 0 success, 1 the run failed, 2 bad arguments (nothing was run). Distinct codes let
 * a scheduler tell "fix the command" apart from "retry later".
 */
@Component
@ConditionalOnProperty(name = "curiosity.cli.enabled", havingValue = "true", matchIfMissing = true)
public class IngestCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int RUN_FAILED = 1;
    static final int BAD_ARGUMENTS = 2;
    private static final String USAGE = "Usage: ingest --region=<code>";

    private final IngestRegionJob job;
    private final RegionCatalog regions;
    private final PrintStream err;
    private int exitCode = OK;

    @Autowired
    public IngestCommand(IngestRegionJob job, RegionCatalog regions) {
        this(job, regions, System.err);
    }

    IngestCommand(IngestRegionJob job, RegionCatalog regions, PrintStream err) {
        this.job = job;
        this.regions = regions;
        this.err = err;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> commands = args.getNonOptionArgs();
        List<String> region = args.getOptionValues("region");
        if (!commands.equals(List.of("ingest")) || region == null || region.size() != 1 || region.getFirst().isBlank()) {
            err.println(USAGE);
            exitCode = BAD_ARGUMENTS;
            return;
        }
        try {
            regions.get(region.getFirst());
        } catch (IllegalArgumentException unknown) {
            err.println(unknown.getMessage());
            exitCode = BAD_ARGUMENTS;
            return;
        }
        try {
            job.run(region.getFirst());
            exitCode = OK;
        } catch (RuntimeException failed) {
            err.println("Ingest failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
