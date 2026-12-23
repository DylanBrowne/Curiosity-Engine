package com.curiosityengine.pipeline.osm;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Stands in for the filter command, so that {@link OsmiumFilterTest} needs no Docker. The first
 * argument says how to behave, the rest are arguments of that behaviour.
 */
class FakeFilterProgram {

    /** Longer than any test waits. It still ends by itself, so a failing test leaves nothing behind for good. */
    private static final Duration HANG = Duration.ofMinutes(2);

    private FakeFilterProgram() {}

    /** The command that starts this program in a JVM of its own. */
    static List<String> command(String... args) {
        try {
            String java = ProcessHandle.current().info().command().orElseThrow();
            Path classes = Path.of(FakeFilterProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Stream.concat(
                    Stream.of(java, "-cp", classes.toString(), FakeFilterProgram.class.getName()),
                    Arrays.stream(args)).toList();
        } catch (URISyntaxException e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] args) throws Exception {
        List<String> rest = Arrays.asList(args).subList(1, args.length);
        switch (args[0]) {
            case "record" -> Files.write(Path.of(rest.getFirst()), rest.subList(1, rest.size()));
            case "exit" -> exit(Integer.parseInt(rest.getFirst()), rest.subList(1, rest.size()));
            case "flood" -> flood(Integer.parseInt(rest.getFirst()));
            case "hang" -> Thread.sleep(HANG);
            case "hang-with-child" -> hangWithChild(Path.of(rest.getFirst()));
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    /** Prints the lines, the last one as an error, and ends with the given code. */
    private static void exit(int code, List<String> lines) {
        lines.subList(0, lines.size() - 1).forEach(System.out::println);
        System.err.println(lines.getLast());
        System.exit(code);
    }

    private static void flood(int bytes) {
        String line = "x".repeat(99);
        for (int written = 0; written < bytes; written += 100) {
            System.out.println(line);
        }
    }

    /** Starts a second hanging program and writes both process IDs to a file. */
    private static void hangWithChild(Path pidFile) throws Exception {
        Process child = new ProcessBuilder(command("hang")).inheritIO().start();
        Path unfinished = pidFile.resolveSibling(pidFile.getFileName() + ".part");
        Files.write(unfinished, List.of(Long.toString(ProcessHandle.current().pid()), Long.toString(child.pid())));
        Files.move(unfinished, pidFile);
        Thread.sleep(HANG);
    }
}
