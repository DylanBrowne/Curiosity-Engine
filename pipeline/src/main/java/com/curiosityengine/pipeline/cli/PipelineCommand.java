package com.curiosityengine.pipeline.cli;

import com.curiosityengine.pipeline.enrich.EnrichJob;
import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.BuildResult;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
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
 * The single command-line entry point: {@code ingest --region=<code>},
 * {@code enrich [--accept-drop]} and {@code build-graph [--accept-drop]}. It routes on the one
 * non-option argument, so adding a command means adding a case to {@link #run}.
 *
 * <p>Exit codes: 0 success, 1 the run failed (including an enrichment or build blocked by a quality check), 2 bad arguments (nothing was run). Distinct codes let
 * a scheduler tell "fix the command" apart from "retry later".
 */
@Component
@ConditionalOnProperty(name = "curiosity.cli.enabled", havingValue = "true", matchIfMissing = true)
public class PipelineCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int RUN_FAILED = 1;
    static final int BAD_ARGUMENTS = 2;
    private static final String USAGE = "Usage: ingest --region=<code> | enrich [--accept-drop] | build-graph [--accept-drop]";

    private final IngestRegionJob ingestJob;
    private final EnrichJob enrichJob;
    private final BuildGraphJob buildGraphJob;
    private final RegionCatalog regions;
    private final PrintStream err;
    private int exitCode = OK;

    @Autowired
    public PipelineCommand(IngestRegionJob ingestJob, EnrichJob enrichJob, BuildGraphJob buildGraphJob,
            RegionCatalog regions) {
        this(ingestJob, enrichJob, buildGraphJob, regions, System.err);
    }

    PipelineCommand(IngestRegionJob ingestJob, EnrichJob enrichJob, BuildGraphJob buildGraphJob,
            RegionCatalog regions, PrintStream err) {
        this.ingestJob = ingestJob;
        this.enrichJob = enrichJob;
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
            case "enrich" -> enrich(args);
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

    private void enrich(ApplicationArguments args) {
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        try {
            EnrichResult result = enrichJob.run(acceptDrop);
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println("Enrichment not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            err.println("Enrich failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private void buildGraph(ApplicationArguments args) {
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        try {
            BuildResult result = buildGraphJob.run(acceptDrop);
            if (result.promoted()) {
                exitCode = OK;
            } else {
                err.println("Graph not promoted; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            err.println("Build failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    /**
     * Validates the options of a command whose only option is a valueless {@code --accept-drop}.
     *
     * @return whether the flag was given, or {@code null} after reporting bad arguments
     */
    private Boolean parseAcceptDrop(ApplicationArguments args) {
        List<String> acceptDrop = args.getOptionValues("accept-drop");
        boolean valid = args.getOptionNames().stream().allMatch("accept-drop"::equals)
                && (acceptDrop == null || acceptDrop.isEmpty());
        if (!valid) {
            badArguments(USAGE);
            return null;
        }
        return acceptDrop != null;
    }

    private static String failedChecks(List<QualityCheckResult> checks) {
        return checks.stream().filter(c -> c.severity() == Severity.BLOCKING && !c.passed())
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
