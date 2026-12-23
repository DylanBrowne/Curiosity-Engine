package com.curiosityengine.pipeline.osm;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Runs the configured filter command, by default osmium in a Docker container (ADR 0005).
 *
 * <p>The command enforces the time limit itself, because killing {@code docker run} does not stop
 * the container it started. Java waits a little longer than that, and kills the program only if it
 * still has not ended.
 */
@Component
class OsmiumFilter implements ExtractFilter {

    private static final Logger log = LoggerFactory.getLogger(OsmiumFilter.class);

    private static final Duration DEFAULT_GRACE = Duration.ofSeconds(30);

    /** How long to wait for the rest of the output once the program has ended. */
    private static final Duration OUTPUT_WAIT = Duration.ofSeconds(5);

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(cacheDir|timeoutSeconds|extract|runDir)}");

    /** What the {@code timeout} program returns when it had to stop the script. */
    private static final int EXIT_TIMED_OUT = 124;

    private final OsmProperties properties;
    private final Path cacheDir;
    private final Duration grace;

    @Autowired
    OsmiumFilter(OsmProperties properties) {
        this(properties, DEFAULT_GRACE);
    }

    /** @param grace how much longer than the filter timeout to wait before killing the program */
    OsmiumFilter(OsmProperties properties, Duration grace) {
        this.properties = properties;
        this.cacheDir = properties.cacheDir().toAbsolutePath().normalize();
        this.grace = grace;
    }

    @Override
    public void run(Path extract, Path runDir) {
        List<String> command = command(nameInCache(extract), nameInCache(runDir));
        log.info("Filtering {}: {}", extract, String.join(" ", command));
        Process process = start(command);
        OutputTail output = new OutputTail();
        Thread reader = Thread.startVirtualThread(() -> output.readFrom(process));
        Duration limit = properties.filterTimeout().plus(grace);
        boolean ended;
        try {
            ended = process.waitFor(limit);
            if (!ended) {
                kill(process);
            }
            reader.join(OUTPUT_WAIT);
        } catch (InterruptedException e) {
            kill(process);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while filtering " + extract, e);
        }
        if (!ended) {
            throw failure("did not stop within " + limit.toSeconds() + " s and was killed", output);
        }
        int exitCode = process.exitValue();
        if (exitCode == EXIT_TIMED_OUT) {
            throw failure("timed out after " + timeoutSeconds() + " s", output);
        }
        if (exitCode != 0) {
            throw failure("failed with exit code " + exitCode, output);
        }
    }

    private List<String> command(String extractName, String runDirName) {
        Map<String, String> values = Map.of(
                "cacheDir", cacheDir.toString(),
                "timeoutSeconds", Long.toString(timeoutSeconds()),
                "extract", extractName,
                "runDir", runDirName);
        return properties.filterCommand().stream()
                .map(word -> PLACEHOLDER.matcher(word)
                        .replaceAll(found -> Matcher.quoteReplacement(values.get(found.group(1)))))
                .toList();
    }

    /** At least 1, because {@code timeout} takes 0 for "no limit". */
    private long timeoutSeconds() {
        return Math.max(1, properties.filterTimeout().toSeconds());
    }

    /** The command only gets names, so what they stand for must be directly inside the cache directory. */
    private String nameInCache(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        if (!cacheDir.equals(absolute.getParent())) {
            throw new IllegalArgumentException(path + " is not directly inside the cache directory " + cacheDir);
        }
        return absolute.getFileName().toString();
    }

    private static Process start(List<String> command) {
        try {
            return new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Could not start the filter program '%s'. Is Docker installed and running?"
                            .formatted(command.getFirst()), e);
        }
    }

    /** Kills the program and what it started. Its children have to be listed while it is still alive. */
    private static void kill(Process process) {
        List<ProcessHandle> started = process.descendants().toList();
        process.destroyForcibly();
        started.forEach(ProcessHandle::destroyForcibly);
    }

    private static IllegalStateException failure(String what, OutputTail output) {
        String hint = output.missingImage() ? "%nBuild it with: docker compose build osmium".formatted() : "";
        return new IllegalStateException("The filter program %s. Its last output:%n%s%s"
                .formatted(what, output.lastLines(), hint));
    }

    /**
     * Reads the output of the program while it runs, since a program whose output nobody reads stops
     * when the pipe is full. Keeps only the end of it. One thread reads while another may ask.
     */
    private static final class OutputTail {

        private static final int MAX_LINES = 20;
        private static final String MISSING_IMAGE = "No such image";

        private final Deque<String> lines = new ArrayDeque<>();
        private boolean missingImage;

        void readFrom(Process process) {
            try (BufferedReader reader = process.inputReader(StandardCharsets.UTF_8)) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    add(line);
                }
            } catch (IOException e) {
                add("(could not read the rest of the output: " + e + ")");
            }
        }

        private synchronized void add(String line) {
            if (lines.size() == MAX_LINES) {
                lines.removeFirst();
            }
            lines.addLast(line);
            missingImage |= line.contains(MISSING_IMAGE);
        }

        synchronized boolean missingImage() {
            return missingImage;
        }

        synchronized String lastLines() {
            return lines.isEmpty() ? "(none)" : String.join(System.lineSeparator(), lines);
        }
    }
}
