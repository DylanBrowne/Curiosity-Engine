package com.curiosityengine.pipeline.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.books.EnrichBooksJob;
import com.curiosityengine.pipeline.enrich.EnrichJob;
import com.curiosityengine.pipeline.enrich.EnrichResult;
import com.curiosityengine.pipeline.graph.BuildGraphJob;
import com.curiosityengine.pipeline.graph.QualityCheckResult;
import com.curiosityengine.pipeline.graph.Severity;
import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.ingest.IngestRegionJob;
import com.curiosityengine.pipeline.music.EnrichMusicJob;
import com.curiosityengine.pipeline.osm.EnrichOsmJob;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.run.RunCounts;
import com.curiosityengine.pipeline.region.RegionCatalog;
import com.curiosityengine.pipeline.story.PickStoriesJob;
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
        registry.add("curiosity.regions.it-cli-osm.display-name", () -> "it-cli-osm");
        registry.add("curiosity.regions.it-cli-osm.bounds.south", () -> "12");
        registry.add("curiosity.regions.it-cli-osm.bounds.west", () -> "12");
        registry.add("curiosity.regions.it-cli-osm.bounds.north", () -> "13");
        registry.add("curiosity.regions.it-cli-osm.bounds.east", () -> "13");
        registry.add("curiosity.regions.it-cli-osm.tile-degrees", () -> "1");
        registry.add("curiosity.regions.it-cli-osm.osm-extract-url",
                () -> "https://example.invalid/it-cli-latest.osm.pbf");
        registry.add("curiosity.regions.it-cli-books.display-name", () -> "it-cli-books");
        registry.add("curiosity.regions.it-cli-books.bounds.south", () -> "14");
        registry.add("curiosity.regions.it-cli-books.bounds.west", () -> "14");
        registry.add("curiosity.regions.it-cli-books.bounds.north", () -> "15");
        registry.add("curiosity.regions.it-cli-books.bounds.east", () -> "15");
        registry.add("curiosity.regions.it-cli-books.tile-degrees", () -> "1");
        registry.add("curiosity.regions.it-cli-books.open-library-place-suffix", () -> "(test.)");
    }

    @Autowired IngestRegionJob job;
    @Autowired BuildGraphJob buildGraphJob;
    @Autowired EnrichMusicJob enrichMusicJob;
    @Autowired EnrichBooksJob enrichBooksJob;
    @Autowired EnrichJob enrichJob;
    @Autowired PickStoriesJob pickStoriesJob;
    @Autowired EnrichOsmJob enrichOsmJob;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired RegionCatalog regions;

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private PipelineCommand command() {
        return new PipelineCommand(job, enrichMusicJob, enrichBooksJob, enrichJob, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));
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
        assertThat(errText()).contains("Usage: ingest --region=<code> "
                + "| enrich-music --region=<code> [--accept-drop] | enrich-books --region=<code> [--accept-drop] "
                + "| enrich [--accept-drop] | pick-stories --curiosity.stories.model=<model> [--accept-drop] "
                + "| enrich-osm --region=<code> [--accept-drop] | build-graph [--accept-drop]");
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

    /** A command whose enrich-music job is a mock, so that no test here can call MusicBrainz. */
    private PipelineCommand commandWith(EnrichMusicJob stub) {
        return new PipelineCommand(job, stub, enrichBooksJob, enrichJob, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @Test
    void enrichMusicRequiresRegion() {
        EnrichMusicJob stub = Mockito.mock(EnrichMusicJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-music"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichMusicRejectsBadOptions() {
        List<List<String>> cases = List.of(
                List.of("enrich-music", "--region=it-cli", "--force"),
                List.of("enrich-music", "--region=it-cli", "--accept-drop=false"),
                List.of("enrich-music", "--region=atlantis"));
        EnrichMusicJob stub = Mockito.mock(EnrichMusicJob.class);
        for (List<String> arguments : cases) {
            PipelineCommand command = commandWith(stub);

            command.run(new DefaultApplicationArguments(arguments.toArray(String[]::new)));

            assertThat(command.getExitCode()).as("%s", arguments).isEqualTo(2);
        }
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichMusicPassesRegionAndAcceptDrop() {
        EnrichMusicJob stub = Mockito.mock(EnrichMusicJob.class);
        Mockito.when(stub.run("it-cli", true)).thenReturn(new EnrichResult(5L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-music", "--region=it-cli", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
        Mockito.verify(stub).run("it-cli", true);
    }

    @Test
    void enrichMusicBlockedExitsOne() {
        EnrichMusicJob stub = Mockito.mock(EnrichMusicJob.class);
        Mockito.when(stub.run("it-cli", false)).thenReturn(new EnrichResult(6L, false, List.of(
                new QualityCheckResult("music_place_count_drop", Severity.BLOCKING, false, "10 of 40 (25%) < 80%")),
                RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-music", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Music not written; blocked by: music_place_count_drop (10 of 40 (25%) < 80%)");
    }

    /** An IllegalArgumentException from the job is a failed run, not a bad argument. */
    @Test
    void enrichMusicFailureExitsOne() {
        EnrichMusicJob stub = Mockito.mock(EnrichMusicJob.class);
        Mockito.when(stub.run("it-cli", false)).thenThrow(new IllegalArgumentException("boom"));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-music", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Enrich-music failed: java.lang.IllegalArgumentException: boom");
    }

    @Test
    void usageListsEnrichMusic() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments());

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("enrich-music --region=<code> [--accept-drop]");
    }

    /** A command whose enrich-books job is a mock, so that no test here can call Open Library. */
    private PipelineCommand commandWith(EnrichBooksJob stub) {
        return new PipelineCommand(job, enrichMusicJob, stub, enrichJob, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions,
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @Test
    void enrichBooksRequiresRegion() {
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-books"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichBooksRejectsBadOptions() {
        List<List<String>> cases = List.of(
                List.of("enrich-books", "--region=it-cli-books", "--force"),
                List.of("enrich-books", "--region=it-cli-books", "--accept-drop=false"),
                List.of("enrich-books", "--region=atlantis"));
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        for (List<String> arguments : cases) {
            PipelineCommand command = commandWith(stub);

            command.run(new DefaultApplicationArguments(arguments.toArray(String[]::new)));

            assertThat(command.getExitCode()).as("%s", arguments).isEqualTo(2);
        }
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichBooksRegionWithoutSuffixExitsTwo() {
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-books", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("curiosity.regions.it-cli.open-library-place-suffix");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichBooksPassesRegionAndAcceptDrop() {
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        Mockito.when(stub.run("it-cli-books", true))
                .thenReturn(new EnrichResult(7L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-books", "--region=it-cli-books", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
        Mockito.verify(stub).run("it-cli-books", true);
    }

    @Test
    void enrichBooksBlockedExitsOne() {
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        Mockito.when(stub.run("it-cli-books", false)).thenReturn(new EnrichResult(8L, false, List.of(
                new QualityCheckResult("book_item_count_drop", Severity.BLOCKING, false, "10 of 40 (25%) < 80%")),
                RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-books", "--region=it-cli-books"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Books not written; blocked by: book_item_count_drop (10 of 40 (25%) < 80%)");
    }

    /** An IllegalArgumentException from the job is a failed run, not a bad argument. */
    @Test
    void enrichBooksFailureExitsOne() {
        EnrichBooksJob stub = Mockito.mock(EnrichBooksJob.class);
        Mockito.when(stub.run("it-cli-books", false)).thenThrow(new IllegalArgumentException("boom"));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-books", "--region=it-cli-books"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Enrich-books failed: java.lang.IllegalArgumentException: boom");
    }

    @Test
    void usageListsEnrichBooks() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments());

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("enrich-books --region=<code> [--accept-drop]");
    }

    /** With several things wrong, the form of the command is reported first, then the region, then its settings. */
    @Test
    void onlyTheFirstOfSeveralBadArgumentsIsReported() {
        List<List<String>> badForm = List.of(
                List.of("enrich-music", "--region=nowhere", "--accept-drop=yes"),
                List.of("enrich-books", "--region=nowhere", "--force"),
                List.of("enrich-books", "--region=it-cli", "--accept-drop=yes"),
                List.of("enrich-osm", "--region=it-cli", "--accept-drop=yes"));
        for (List<String> arguments : badForm) {
            err.reset();
            PipelineCommand command = command();

            command.run(new DefaultApplicationArguments(arguments.toArray(String[]::new)));

            assertThat(command.getExitCode()).as("%s", arguments).isEqualTo(2);
            assertThat(errText().lines()).as("%s", arguments).singleElement().asString().startsWith("Usage: ");
        }
    }

    @Test
    void enrichBlockedExitsOne() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(false)).thenReturn(new EnrichResult(1L, false, List.of(
                new QualityCheckResult("summary_count_drop", Severity.BLOCKING, false,
                        "1200 of 3900 (31%) < 80%"),
                new QualityCheckResult("image_count_drop", Severity.BLOCKING, true, "ok")),
                RunCounts.ZERO));
        PipelineCommand command = new PipelineCommand(job, enrichMusicJob, enrichBooksJob, stub, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains(
                "Enrichment not written; blocked by: summary_count_drop (1200 of 3900 (31%) < 80%)")
                .doesNotContain("image_count_drop");
    }

    @Test
    void enrichBlockedByTwoChecksNamesBoth() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(false)).thenReturn(new EnrichResult(1L, false, List.of(
                new QualityCheckResult("summary_count_drop", Severity.BLOCKING, false, "current=10 next=7 min=8"),
                new QualityCheckResult("image_count_drop", Severity.BLOCKING, false, "current=5 next=1 min=4")),
                RunCounts.ZERO));
        PipelineCommand command = new PipelineCommand(job, enrichMusicJob, enrichBooksJob, stub, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText().strip()).isEqualTo("Enrichment not written; blocked by: "
                + "summary_count_drop (current=10 next=7 min=8); image_count_drop (current=5 next=1 min=4)");
    }

    @Test
    void enrichAcceptDropIsPassedToTheJob() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(true)).thenReturn(new EnrichResult(2L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = new PipelineCommand(job, enrichMusicJob, enrichBooksJob, stub, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
    }

    @Test
    void enrichFailureExitsOne() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        Mockito.when(stub.run(false)).thenThrow(new IllegalStateException("boom"));
        PipelineCommand command = new PipelineCommand(job, enrichMusicJob, enrichBooksJob, stub, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Enrich failed: java.lang.IllegalStateException: boom");
    }

    @Test
    void ingestRejectsAcceptDrop() {
        IngestRegionJob stub = Mockito.mock(IngestRegionJob.class);
        PipelineCommand command = new PipelineCommand(stub, enrichMusicJob, enrichBooksJob, enrichJob, pickStoriesJob,
                enrichOsmJob,
                buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("ingest", "--region=x", "--accept-drop"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichRejectsRegion() {
        EnrichJob stub = Mockito.mock(EnrichJob.class);
        PipelineCommand command = new PipelineCommand(job, enrichMusicJob, enrichBooksJob, stub, pickStoriesJob,
                enrichOsmJob, buildGraphJob, regions, new PrintStream(err, true, StandardCharsets.UTF_8));

        command.run(new DefaultApplicationArguments("enrich", "--region=x"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    /** A command whose enrich-osm job is a mock, so that no test here can start a download. */
    private PipelineCommand commandWith(EnrichOsmJob stub) {
        return new PipelineCommand(job, enrichMusicJob, enrichBooksJob, enrichJob, pickStoriesJob, stub,
                buildGraphJob,
                regions, new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @Test
    void enrichOsmRequiresRegion() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichOsmUnknownRegionListsKnownRegions() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=atlantis"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("atlantis").contains("it-cli-osm");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichOsmRegionWithoutExtractUrlExitsTwo() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=it-cli"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("curiosity.regions.it-cli.osm-extract-url");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichOsmUnknownOptionExitsTwo() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=it-cli-osm", "--force"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("Usage");
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichOsmRejectsBadOptionValues() {
        List<List<String>> cases = List.of(
                List.of("enrich-osm", "--region=it-cli-osm", "--region=it-cli-osm"),
                List.of("enrich-osm", "--region="),
                List.of("enrich-osm", "--region=it-cli-osm", "--accept-drop=false"));
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        for (List<String> arguments : cases) {
            err.reset();
            PipelineCommand command = commandWith(stub);

            command.run(new DefaultApplicationArguments(arguments.toArray(String[]::new)));

            assertThat(command.getExitCode()).as("%s", arguments).isEqualTo(2);
            assertThat(errText()).as("%s", arguments).contains("Usage");
        }
        Mockito.verifyNoInteractions(stub);
    }

    @Test
    void enrichOsmPassesRegionAndAcceptDrop() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        Mockito.when(stub.run("it-cli-osm", true))
                .thenReturn(new EnrichResult(3L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=it-cli-osm", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
        Mockito.verify(stub).run("it-cli-osm", true);
    }

    @Test
    void enrichOsmBlockedExitsOne() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        Mockito.when(stub.run("it-cli-osm", false)).thenReturn(new EnrichResult(4L, false, List.of(
                new QualityCheckResult("osm_link_count_drop", Severity.BLOCKING, false, "10 of 40 (25%) < 80%")),
                RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=it-cli-osm"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("OSM data not written; blocked by: osm_link_count_drop (10 of 40 (25%) < 80%)");
    }

    /** An IllegalArgumentException from the job is a failed run, not a bad argument. */
    @Test
    void enrichOsmFailureExitsOne() {
        EnrichOsmJob stub = Mockito.mock(EnrichOsmJob.class);
        Mockito.when(stub.run("it-cli-osm", false)).thenThrow(new IllegalArgumentException("boom"));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("enrich-osm", "--region=it-cli-osm"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Enrich-osm failed: java.lang.IllegalArgumentException: boom");
    }

    @Test
    void usageListsEnrichOsm() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments());

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("enrich-osm --region=<code> [--accept-drop]");
    }

    /** A command whose pick-stories job is a mock with a picker, so that no test here can call a model. */
    private PipelineCommand commandWith(PickStoriesJob stub) {
        return new PipelineCommand(job, enrichMusicJob, enrichBooksJob, enrichJob, stub, enrichOsmJob, buildGraphJob,
                regions, new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private static PickStoriesJob pickStoriesStub() {
        PickStoriesJob stub = Mockito.mock(PickStoriesJob.class);
        Mockito.when(stub.hasPicker()).thenReturn(true);
        return stub;
    }

    /** The real job: it has no picker, because no model is set. */
    @Test
    void pickStoriesWithoutAPickerExitsTwoAndRecordsNoRun() {
        long runsBefore = runCount();
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments("pick-stories", "--accept-drop"));

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("No story picker is configured",
                "--curiosity.stories.model=claude-haiku-5-5", "costs money");
        assertThat(runCount()).isEqualTo(runsBefore);
    }

    private long runCount() {
        return jdbc.sql("select count(*) from ops.pipeline_runs").query(Long.class).single();
    }

    @Test
    void pickStoriesRejectsBadOptions() {
        List<List<String>> cases = List.of(
                List.of("pick-stories", "--region=it-cli"),
                List.of("pick-stories", "--force"),
                List.of("pick-stories", "--accept-drop=yes"));
        PickStoriesJob stub = pickStoriesStub();
        for (List<String> arguments : cases) {
            err.reset();
            PipelineCommand command = commandWith(stub);

            command.run(new DefaultApplicationArguments(arguments.toArray(String[]::new)));

            assertThat(command.getExitCode()).as("%s", arguments).isEqualTo(2);
            assertThat(errText()).as("%s", arguments).contains("Usage");
        }
        Mockito.verify(stub, Mockito.never()).run(Mockito.anyBoolean());
    }

    /** The way the message says to turn the picker on must not count as an unknown option. */
    @Test
    void pickStoriesTakesTheModelOnTheCommandLine() {
        PickStoriesJob stub = pickStoriesStub();
        Mockito.when(stub.run(false)).thenReturn(new EnrichResult(5L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("pick-stories", "--curiosity.stories.model=claude-haiku-5-5"));

        assertThat(command.getExitCode()).isZero();
        assertThat(errText()).isEmpty();
        Mockito.verify(stub).run(false);
    }

    @Test
    void pickStoriesPassesAcceptDrop() {
        PickStoriesJob stub = pickStoriesStub();
        Mockito.when(stub.run(true)).thenReturn(new EnrichResult(9L, true, List.of(), RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("pick-stories", "--accept-drop"));

        assertThat(command.getExitCode()).isZero();
        Mockito.verify(stub).run(true);
    }

    @Test
    void pickStoriesBlockedExitsOne() {
        PickStoriesJob stub = pickStoriesStub();
        Mockito.when(stub.run(false)).thenReturn(new EnrichResult(10L, false, List.of(
                new QualityCheckResult("story_hook_count_drop", Severity.BLOCKING, false, "10 of 40 (25%) < 80%")),
                RunCounts.ZERO));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("pick-stories"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Stories not written; blocked by: story_hook_count_drop (10 of 40 (25%) < 80%)");
    }

    @Test
    void pickStoriesFailureExitsOne() {
        PickStoriesJob stub = pickStoriesStub();
        Mockito.when(stub.run(false)).thenThrow(new IllegalStateException("boom"));
        PipelineCommand command = commandWith(stub);

        command.run(new DefaultApplicationArguments("pick-stories"));

        assertThat(command.getExitCode()).isEqualTo(1);
        assertThat(errText()).contains("Pick-stories failed: java.lang.IllegalStateException: boom");
    }

    @Test
    void usageListsPickStories() {
        PipelineCommand command = command();

        command.run(new DefaultApplicationArguments());

        assertThat(command.getExitCode()).isEqualTo(2);
        assertThat(errText()).contains("pick-stories --curiosity.stories.model=<model> [--accept-drop]");
    }
}
