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
import java.util.function.Supplier;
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
        try {
            switch (command) {
                case "ingest" -> ingest(args);
                case "enrich-music" -> enrichMusic(args);
                case "enrich-books" -> enrichBooks(args);
                case "enrich" -> enrich(args);
                case "pick-stories" -> pickStories(args);
                case "enrich-osm" -> enrichOsm(args);
                case "build-graph" -> buildGraph(args);
                default -> throw new BadArguments(USAGE);
            }
        } catch (BadArguments bad) {
            err.println(bad.getMessage());
            exitCode = BAD_ARGUMENTS;
        }
    }

    private void ingest(ApplicationArguments args) {
        requireOnly(args, "region");
        Region region = region(args);
        try {
            ingestJob.run(region.code());
            exitCode = OK;
        } catch (RuntimeException failed) {
            err.println("Ingest failed: " + failed); // details and the run id are in the log and ops.pipeline_runs
            exitCode = RUN_FAILED;
        }
    }

    private void enrichMusic(ApplicationArguments args) {
        requireOnly(args, "region", "accept-drop");
        boolean acceptDrop = acceptDrop(args);
        Region region = region(args);
        runGuarded("Enrich-music", "Music", () -> enrichMusicJob.run(region.code(), acceptDrop));
    }

    private void enrichBooks(ApplicationArguments args) {
        requireOnly(args, "region", "accept-drop");
        boolean acceptDrop = acceptDrop(args);
        Region region = region(args);
        configured(region::requiredOpenLibraryPlaceSuffix);
        runGuarded("Enrich-books", "Books", () -> enrichBooksJob.run(region.code(), acceptDrop));
    }

    private void enrich(ApplicationArguments args) {
        requireOnly(args, "accept-drop");
        boolean acceptDrop = acceptDrop(args);
        runGuarded("Enrich", "Enrichment", () -> enrichJob.run(acceptDrop));
    }

    private void pickStories(ApplicationArguments args) {
        // The model is a setting, but one that is usually given here, for the run that is to cost money.
        requireOnly(args, "accept-drop", "curiosity.stories.model");
        boolean acceptDrop = acceptDrop(args);
        if (!pickStoriesJob.hasPicker()) {
            throw new BadArguments("No story picker is configured, so pick-stories cannot run. A run costs money; "
                    + "add --curiosity.stories.model=claude-haiku-5-5 to turn the picker on.");
        }
        runGuarded("Pick-stories", "Stories", () -> pickStoriesJob.run(acceptDrop));
    }

    private void enrichOsm(ApplicationArguments args) {
        requireOnly(args, "region", "accept-drop");
        boolean acceptDrop = acceptDrop(args);
        Region region = region(args);
        configured(region::requiredOsmExtractUrl);
        runGuarded("Enrich-osm", "OSM data", () -> enrichOsmJob.run(region.code(), acceptDrop));
    }

    private void buildGraph(ApplicationArguments args) {
        requireOnly(args, "accept-drop");
        boolean acceptDrop = acceptDrop(args);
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
     * Runs a job that the drop guard can stop, and reports how it ended.
     *
     * @param command starts the message when the run failed
     * @param data    what the job would have written, starts the message when the guard stopped the run
     */
    private void runGuarded(String command, String data, Supplier<EnrichResult> job) {
        try {
            EnrichResult result = job.get();
            if (result.written()) {
                exitCode = OK;
            } else {
                err.println(data + " not written; blocked by: " + failedChecks(result.checks()));
                exitCode = RUN_FAILED;
            }
        } catch (RuntimeException failed) {
            // Details and the run id are in the log and ops.pipeline_runs.
            err.println(command + " failed: " + failed);
            exitCode = RUN_FAILED;
        }
    }

    /** Refuses any option but the allowed ones. */
    private static void requireOnly(ApplicationArguments args, String... allowed) {
        if (!Set.of(allowed).containsAll(args.getOptionNames())) {
            throw new BadArguments(USAGE);
        }
    }

    /** Reads the one {@code --region=<code>} a command needs. */
    private Region region(ApplicationArguments args) {
        List<String> codes = args.getOptionValues("region");
        if (codes == null || codes.size() != 1 || codes.getFirst().isBlank()) {
            throw new BadArguments(USAGE);
        }
        return configured(() -> regions.get(codes.getFirst()));
    }

    /** Whether the valueless {@code --accept-drop} was given. */
    private static boolean acceptDrop(ApplicationArguments args) {
        List<String> values = args.getOptionValues("accept-drop");
        if (values != null && !values.isEmpty()) {
            throw new BadArguments(USAGE);
        }
        return values != null;
    }

    /**
     * Reads a setting that the command needs. The jobs check these too, but here a missing one counts as a bad
     * argument, not as a failed run.
     */
    private static <T> T configured(Supplier<T> setting) {
        try {
            return setting.get();
        } catch (IllegalArgumentException missing) {
            throw new BadArguments(missing.getMessage());
        }
    }

    private static String failedChecks(List<QualityCheckResult> checks) {
        return checks.stream().filter(c -> c.severity() == Severity.BLOCKING && !c.passed())
                .map(c -> c.name() + " (" + c.detail() + ")").collect(Collectors.joining("; "));
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    /** Stops a command before it runs anything. The message is for the person who typed it. */
    private static final class BadArguments extends RuntimeException {
        BadArguments(String message) {
            super(message);
        }
    }
}
