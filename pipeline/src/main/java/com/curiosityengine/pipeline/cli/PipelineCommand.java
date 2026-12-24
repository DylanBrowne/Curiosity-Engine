package com.curiosityengine.pipeline.cli;

import com.curiosityengine.pipeline.books.EnrichBooksJob;
import com.curiosityengine.pipeline.enrich.EnrichJob;
import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.BuildResult;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.music.EnrichMusicJob;
import com.curiosityengine.pipeline.osm.EnrichOsmJob;
import com.curiosityengine.pipeline.region.Region;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.story.PickStoriesJob;
import java.io.PrintStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The single command-line entry point: {@code ingest --region=<code>},
 * {@code enrich-music --region=<code> [--accept-drop]},
 * {@code enrich-books --region=<code> [--accept-drop]}, {@code enrich [--accept-drop]},
 * {@code pick-stories --curiosity.stories.model=<model> [--accept-drop]},
 * {@code enrich-osm --region=<code> [--accept-drop]} and {@code build-graph [--accept-drop]}, listed in
 * the order they are run. It routes on the one non-option argument, so adding a command means adding a
 * case to {@link #run}.
 *
 * <p>Exit codes: 0 success, 1 the run failed (including an enrichment or build blocked by a quality
 * check), 2 bad arguments (nothing was run). Distinct codes let a scheduler tell "fix the command" apart
 * from "retry later".
 */
@Component
@ConditionalOnProperty(name = "curiosity.cli.enabled", havingValue = "true", matchIfMissing = true)
public class PipelineCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int RUN_FAILED = 1;
    static final int BAD_ARGUMENTS = 2;
    private static final String USAGE = "Usage: ingest --region=<code> "
            + "| enrich-music --region=<code> [--accept-drop] | enrich-books --region=<code> [--accept-drop] "
            + "| enrich [--accept-drop] | pick-stories --curiosity.stories.model=<model> [--accept-drop] "
            + "| enrich-osm --region=<code> [--accept-drop] | build-graph [--accept-drop]";

    private final IngestRegionJob ingestJob;
    private final EnrichMusicJob enrichMusicJob;
    private final EnrichBooksJob enrichBooksJob;
    private final EnrichJob enrichJob;
    private final PickStoriesJob pickStoriesJob;
    private final EnrichOsmJob enrichOsmJob;
    private final BuildGraphJob buildGraphJob;
    private final RegionCatalog regions;
    private final PrintStream err;
    private int exitCode = OK;

    @Autowired
    public PipelineCommand(IngestRegionJob ingestJob, EnrichMusicJob enrichMusicJob, EnrichBooksJob enrichBooksJob,
            EnrichJob enrichJob, PickStoriesJob pickStoriesJob, EnrichOsmJob enrichOsmJob,
            BuildGraphJob buildGraphJob, RegionCatalog regions) {
        this(ingestJob, enrichMusicJob, enrichBooksJob, enrichJob, pickStoriesJob, enrichOsmJob, buildGraphJob,
                regions, System.err);
    }

    PipelineCommand(IngestRegionJob ingestJob, EnrichMusicJob enrichMusicJob, EnrichBooksJob enrichBooksJob,
            EnrichJob enrichJob, PickStoriesJob pickStoriesJob, EnrichOsmJob enrichOsmJob,
            BuildGraphJob buildGraphJob, RegionCatalog regions, PrintStream err) {
        this.ingestJob = ingestJob;
        this.enrichMusicJob = enrichMusicJob;
        this.enrichBooksJob = enrichBooksJob;
        this.enrichJob = enrichJob;
        this.pickStoriesJob = pickStoriesJob;
        this.enrichOsmJob = enrichOsmJob;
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
            case "enrich-music" -> enrichMusic(args);
            case "enrich-books" -> enrichBooks(args);
            case "enrich" -> enrich(args);
            case "pick-stories" -> pickStories(args);
            case "enrich-osm" -> enrichOsm(args);
            case "build-graph" -> buildGraph(args);
            default -> badArguments(USAGE);
        }
    }

    private void ingest(ApplicationArguments args) {
        if (!takesOnly(args, "region")) {
            return;
        }
        Region region = parseRegion(args);
        if (region == null) {
            return;
        }
        try {
            ingestJob.run(region.code());
            exitCode = OK;
        } catch (RuntimeException failed) {
            err.println("Ingest failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private void enrichMusic(ApplicationArguments args) {
        if (!takesOnly(args, "region", "accept-drop")) {
            return;
        }
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        Region region = parseRegion(args);
        if (region == null) {
            return;
        }
        try {
            EnrichResult result = enrichMusicJob.run(region.code(), acceptDrop);
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println("Music not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            // Details and the run id are in the log and ops.pipeline_runs.
            err.println("Enrich-music failed: " + failed);
            exitCode = RUN_FAILED;
        }
    }

    private void enrichBooks(ApplicationArguments args) {
        if (!takesOnly(args, "region", "accept-drop")) {
            return;
        }
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        Region region = parseRegion(args);
        if (region == null) {
            return;
        }
        try {
            region.requiredOpenLibraryPlaceSuffix(); // here, so that it counts as a bad argument, not a failed run
        } catch (IllegalArgumentException noSuffix) {
            badArguments(noSuffix.getMessage());
            return;
        }
        try {
            EnrichResult result = enrichBooksJob.run(region.code(), acceptDrop);
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println("Books not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            // Details and the run id are in the log and ops.pipeline_runs.
            err.println("Enrich-books failed: " + failed);
            exitCode = RUN_FAILED;
        }
    }

    private void enrich(ApplicationArguments args) {
        if (!takesOnly(args, "accept-drop")) {
            return;
        }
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

    private void pickStories(ApplicationArguments args) {
        // The model is a setting, but one that is usually given here, for the run that is to cost money.
        if (!takesOnly(args, "accept-drop", "curiosity.stories.model")) {
            return;
        }
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        if (!pickStoriesJob.hasPicker()) {
            // Nothing was run.
            badArguments("No story picker is configured, so pick-stories cannot run. A run costs money; "
                    + "add --curiosity.stories.model=claude-haiku-5-5 to turn the picker on.");
            return;
        }
        try {
            EnrichResult result = pickStoriesJob.run(acceptDrop);
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println("Stories not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            // Details and the run id are in the log and ops.pipeline_runs.
            err.println("Pick-stories failed: " + failed);
            exitCode = RUN_FAILED;
        }
    }

    private void enrichOsm(ApplicationArguments args) {
        if (!takesOnly(args, "region", "accept-drop")) {
            return;
        }
        Boolean acceptDrop = parseAcceptDrop(args);
        if (acceptDrop == null) {
            return;
        }
        Region region = parseRegion(args);
        if (region == null) {
            return;
        }
        try {
            region.requiredOsmExtractUrl(); // checked here so that it counts as a bad argument, not a failed run
        } catch (IllegalArgumentException noExtract) {
            badArguments(noExtract.getMessage());
            return;
        }
        try {
            EnrichResult result = enrichOsmJob.run(region.code(), acceptDrop);
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println("OSM data not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            err.println("Enrich-osm failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private void buildGraph(ApplicationArguments args) {
        if (!takesOnly(args, "accept-drop")) {
            return;
        }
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

    /** Whether the command was given no option but the allowed ones; reports bad arguments if not. */
    private boolean takesOnly(ApplicationArguments args, String... allowed) {
        boolean valid = Set.of(allowed).containsAll(args.getOptionNames());
        if (!valid) {
            badArguments(USAGE);
        }
        return valid;
    }

    /**
     * Reads the one {@code --region=<code>} a command needs.
     *
     * @return the configured region, or {@code null} after reporting bad arguments
     */
    private Region parseRegion(ApplicationArguments args) {
        List<String> region = args.getOptionValues("region");
        if (region == null || region.size() != 1 || region.getFirst().isBlank()) {
            badArguments(USAGE);
            return null;
        }
        try {
            return regions.get(region.getFirst());
        } catch (IllegalArgumentException unknown) {
            badArguments(unknown.getMessage());
            return null;
        }
    }

    /**
     * Reads the valueless {@code --accept-drop}.
     *
     * @return whether the flag was given, or {@code null} after reporting bad arguments
     */
    private Boolean parseAcceptDrop(ApplicationArguments args) {
        List<String> acceptDrop = args.getOptionValues("accept-drop");
        if (acceptDrop != null && !acceptDrop.isEmpty()) {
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
