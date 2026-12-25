package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OsmiumFilterTest {

    /** Relative, as in the default settings. Nothing is ever created there. */
    private static final Path CACHE = Path.of("cache of OsmiumFilterTest");
    private static final Path EXTRACT = CACHE.resolve("washington-261221.osm.pbf");
    private static final Path RUN_DIR = CACHE.resolve("run-7");
    private static final Duration AMPLE = Duration.ofMinutes(1);

    @TempDir
    Path tempDir;

    @Test
    void replacesPlaceholders() {
        Path record = tempDir.resolve("arguments.txt");

        run(Duration.ofMinutes(2), "record", record.toString(), "{cacheDir}:/data", "{timeoutSeconds}",
                "/data/{extract}", "/data/{runDir}", "{runDir}+{extract}+{runDir}", "{other}");

        assertThat(record).content().isEqualToNormalizingNewlines("""
                %s:/data
                120
                /data/washington-261221.osm.pbf
                /data/run-7
                run-7+washington-261221.osm.pbf+run-7
                {other}
                """.formatted(CACHE.toAbsolutePath()));
    }

    @Test
    void aTimeoutUnderASecondIsNotPassedOnAsZero() {
        // timeout(1) takes 0 for "no limit".
        Path record = tempDir.resolve("arguments.txt");

        filter(Duration.ofMillis(1), AMPLE, FakeFilterProgram.command("record", record.toString(), "{timeoutSeconds}"))
                .run(EXTRACT, RUN_DIR);

        assertThat(record).content().isEqualToIgnoringNewLines("1");
    }

    @Test
    void failureShowsExitCodeAndOutput() {
        String[] args = Stream.concat(
                Stream.of("exit", "3"),
                IntStream.rangeClosed(1, 25).mapToObj("line %02d"::formatted)).toArray(String[]::new);

        assertThatThrownBy(() -> run(AMPLE, args))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exit code 3")
                .hasMessageContaining("line 06")
                .hasMessageContaining("line 25") // written to standard error
                .hasMessageNotContaining("line 05")
                .hasMessageNotContaining("docker compose build");
    }

    @Test
    void missingImageNamesTheBuildCommand() {
        assertThatThrownBy(() -> run(AMPLE, "exit", "125",
                "docker: Error response from daemon: No such image: curiosity-osmium:latest"))
                .hasMessageContaining("exit code 125")
                .hasMessageContaining("Build it with: docker compose build osmium");
    }

    @Test
    void exit124ReadsAsTimeout() {
        assertThatThrownBy(() -> run(Duration.ofMinutes(2), "exit", "124", "reading"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("timed out after 120 s")
                .hasMessageContaining("reading");
    }

    @Test
    void hangingProgramIsKilled() {
        List<ProcessHandle> before = ProcessHandle.current().children().toList();
        Instant start = Instant.now();

        assertThatThrownBy(() -> filter(Duration.ofSeconds(1), Duration.ofSeconds(1), FakeFilterProgram.command("hang"))
                .run(EXTRACT, RUN_DIR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did not stop within 2 s and was killed");

        assertThat(Duration.between(start, Instant.now())).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(30));
        assertEnd(ProcessHandle.current().children().filter(child -> !before.contains(child)).toList());
    }

    @Test
    void interruptionKillsTheProgramAndWhatItStarted() throws Exception {
        Path pidFile = tempDir.resolve("pids.txt");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean interruptFlag = new AtomicBoolean();
        Thread caller = Thread.ofPlatform().start(() -> {
            failure.set(catchThrowable(() -> run(AMPLE, "hang-with-child", pidFile.toString())));
            interruptFlag.set(Thread.currentThread().isInterrupted());
        });
        List<ProcessHandle> started = awaitProcesses(pidFile);

        caller.interrupt();
        caller.join(Duration.ofSeconds(30));

        assertThat(caller.isAlive()).isFalse();
        assertThat(failure.get()).isInstanceOf(IllegalStateException.class).hasMessageContaining("Interrupted");
        assertThat(interruptFlag).isTrue();
        assertThat(started).hasSize(2);
        assertEnd(started);
    }

    @Test
    void unknownProgramIsExplained() {
        assertThatThrownBy(() -> filter(AMPLE, AMPLE, List.of("no-such-program-anywhere", "{extract}"))
                .run(EXTRACT, RUN_DIR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no-such-program-anywhere")
                .hasMessageContaining("Is Docker installed and running?")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    void largeOutputDoesNotBlock() {
        assertThatCode(() -> run(AMPLE, "flood", "1000000")).doesNotThrowAnyException();
    }

    @Test
    void rejectsPathsThatAreNotDirectlyInTheCache() {
        Path record = tempDir.resolve("arguments.txt");
        OsmiumFilter filter = filter(AMPLE, AMPLE, FakeFilterProgram.command("record", record.toString()));

        for (Path outside : List.of(tempDir.resolve("x"), CACHE, CACHE.resolve("a").resolve("b"),
                CACHE.resolve("..").resolve("x"))) {
            assertThatThrownBy(() -> filter.run(outside, RUN_DIR)).as("extract %s", outside)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(outside.toString());
            assertThatThrownBy(() -> filter.run(EXTRACT, outside)).as("run folder %s", outside)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(outside.toString());
        }

        assertThat(record).as("the program was not started").doesNotExist();
    }

    private static void run(Duration timeout, String... fakeProgramArgs) {
        filter(timeout, Duration.ofSeconds(30), FakeFilterProgram.command(fakeProgramArgs)).run(EXTRACT, RUN_DIR);
    }

    private static OsmiumFilter filter(Duration timeout, Duration grace, List<String> command) {
        return new OsmiumFilter(
                new OsmProperties(CACHE, Duration.ofMinutes(1), command, timeout, 10000, 250, Set.of(), null), grace);
    }

    /** A killed program can take a moment to disappear. One that was not killed hangs for minutes. */
    private static void assertEnd(List<ProcessHandle> processes) {
        for (ProcessHandle process : processes) {
            assertThat(process.onExit()).as("end of process %s", process.pid())
                    .succeedsWithin(Duration.ofSeconds(10));
        }
    }

    private static List<ProcessHandle> awaitProcesses(Path pidFile) throws IOException, InterruptedException {
        Instant deadline = Instant.now().plusSeconds(30);
        while (!Files.exists(pidFile)) {
            assertThat(Instant.now()).as("the fake program has started").isBefore(deadline);
            Thread.sleep(20);
        }
        return Files.readAllLines(pidFile).stream()
                .map(pid -> ProcessHandle.of(Long.parseLong(pid)).orElseThrow())
                .toList();
    }
}
