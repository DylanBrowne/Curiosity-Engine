package com.curiosityengine.pipeline.osm;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Stands in for osmium. The "extract" is a text file that a test wrote: the snapshot time, then GeoJSON
 * lines and OPL lines. Like the real script, this keeps the lines that contain one of the patterns.
 */
final class FakeExtractFilter implements ExtractFilter {

    /** One call, with the names of the files that were in the run folder before the filter wrote any. */
    record Call(Path extract, Path runDir, List<String> filesBefore) {}

    @FunctionalInterface
    private interface Release {
        void run() throws IOException;
    }

    private final List<Call> calls = new ArrayList<>();
    private RuntimeException failure;
    private boolean leaveLockedFile;
    private Release release = () -> {};

    List<Call> calls() {
        return List.copyOf(calls);
    }

    /** Makes every call fail halfway, after some output has been written. */
    void failWith(RuntimeException failure) {
        this.failure = failure;
    }

    /** Leaves a file in the run folder that cannot be deleted before {@link #reset}. */
    void leaveLockedFile() {
        leaveLockedFile = true;
    }

    /** Forgets everything a test asked for, and unlocks the file. */
    void reset() throws IOException {
        release.run();
        release = () -> {};
        calls.clear();
        failure = null;
        leaveLockedFile = false;
    }

    @Override
    public void run(Path extract, Path runDir) {
        try {
            calls.add(new Call(extract, runDir, fileNames(runDir)));
            if (leaveLockedFile) {
                lockAFileIn(runDir);
            }
            List<String> lines = Files.readAllLines(extract);
            Files.writeString(runDir.resolve(FilterFiles.SNAPSHOT), lines.getFirst() + "\n");
            filter(lines, "{", runDir, FilterFiles.FEATURE_PATTERNS, FilterFiles.FEATURES);
            if (failure != null) {
                throw failure;
            }
            filter(lines, "r", runDir, FilterFiles.RELATION_PATTERNS, FilterFiles.RELATIONS);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void filter(List<String> lines, String start, Path runDir, String patternFile, String output)
            throws IOException {
        List<String> patterns = Files.readAllLines(runDir.resolve(patternFile));
        Files.write(runDir.resolve(output), lines.stream()
                .filter(line -> line.startsWith(start) && patterns.stream().anyMatch(line::contains))
                .toList());
    }

    /** Windows refuses to delete a file that Java has open this way. Elsewhere the folder's permissions decide. */
    private void lockAFileIn(Path runDir) throws IOException {
        Path folder = Files.createDirectory(runDir.resolve("locked"));
        Path file = Files.createFile(folder.resolve("file"));
        FileStore store = Files.getFileStore(folder);
        if (store.supportsFileAttributeView(PosixFileAttributeView.class)) {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"));
            release = () -> Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));
        } else {
            RandomAccessFile open = new RandomAccessFile(file.toFile(), "rw");
            release = open::close;
        }
    }

    private static List<String> fileNames(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }
}
