package com.curiosityengine.pipeline.cli;

import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.BuildResult;
import com.curiosityengine.pipeline.graph.Severity;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.region.RegionCatalog;
import java.io.PrintStream;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The single command-line entry point: {@code ingest --region=<code>} and
 * {@code build-graph [--accept-drop]}. It routes on the one
 * non-option argument, so adding a command means adding a case to {@link #run}.
 *
 * <p>Exit codes: 0 success, 1 the run failed (including a build blocked by a quality check), 2 bad arguments (nothing was run). Distinct codes let
 * a scheduler tell "fix the command" apart from "retry later".
 */
@Component
@ConditionalOnProperty(name = "curiosity.cli.enabled", havingValue = "true", matchIfMissing = true)
public class PipelineCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int RUN_FAILED = 1;
    static final int BAD_ARGUMENTS = 2;
    private static final String USAGE = "Usage: ingest --region=<code> | build-graph [--accept-drop]";

    private final IngestRegionJob ingestJob;
    private final BuildGraphJob buildGraphJob;
    private final RegionCatalog regions;
    private final PrintStream err;
    private int exitCode = OK;

    @Autowired
    public PipelineCommand(IngestRegionJob ingestJob, BuildGraphJob buildGraphJob, RegionCatalog regions) {
        this(ingestJob, buildGraphJob, regions, System.err);
    }

    PipelineCommand(IngestRegionJob ingestJob, BuildGraphJob buildGraphJob, RegionCatalog regions,
            PrintStream err) {
        this.ingestJob = ingestJob;
        this.buildGraphJob = buildGraphJob;
        this.regions = regions;
        this.err = err;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> commands = args.getNonOptionArgs();
        String command = commands.size() == 1 ? commands.getFirst() : "";
        switch (command) {
            case "ingest" -> ingest(args);
            case "build-graph" -> buildGraph(args);
            default -> badArguments(USAGE);
        }
    }

    private void ingest(ApplicationArguments args) {
        List<String> region = args.getOptionValues("region");
        boolean onlyRegion = args.getOptionNames().stream().allMatch("region"::equals);
        if (!onlyRegion || region == null || region.size() != 1 || region.getFirst().isBlank()) {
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

    private void buildGraph(ApplicationArguments args) {
        List<String> acceptDrop = args.getOptionValues("accept-drop");
        boolean valid = args.getOptionNames().stream().allMatch("accept-drop"::equals)
                && (acceptDrop == null || acceptDrop.isEmpty());
        if (!valid) {
            badArguments(USAGE);
            return;
        }
        try {
            BuildResult result = buildGraphJob.run(acceptDrop != null);
            if (result.promoted()) {
                exitCode = OK;
            } else {
                err.println("Graph not promoted; blocked by: " + failedChecks(result));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            err.println("Build failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private static String failedChecks(BuildResult result) {
        return result.checks().stream().filter(c -> c.severity() == Severity.BLOCKING && !c.passed())
                .map(c -> c.name() + " (" + c.detail() + ")").collect(Collectors.joining("; "));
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
