package com.curiosityengine.pipeline.osm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Writes the two files of fixed strings that the filter script gives to {@code grep}. A line is kept
 * if it has a claimed ID or any {@code wikidata} tag. This only narrows the stream, and Java applies
 * the real rules afterwards.
 *
 * <p>Neither file may be empty or hold a blank line: a blank pattern would make grep keep everything.
 */
final class FilterPatterns {

    private static final Pattern FEATURE_ID = Pattern.compile("[nwr][1-9][0-9]*");

    private FilterPatterns() {}

    /**
     * @param claimedIds feature IDs such as {@code w123}
     * @throws IllegalArgumentException if one is not a feature ID. Nothing is written then
     */
    static void write(Collection<String> claimedIds, Path runDir) {
        List<String> features = new ArrayList<>();
        List<String> relations = new ArrayList<>();
        for (String id : new TreeSet<>(claimedIds)) {
            if (!FEATURE_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("Not an OpenStreetMap feature ID: \"" + id + "\"");
            }
            OsmType type = type(id.charAt(0));
            String number = id.substring(1);
            features.add("\"@type\":\"" + type.osmName() + "\",\"@id\":" + number + ",");
            if (type == OsmType.RELATION) {
                relations.add("r" + number + " v");
            }
        }
        features.add("\"wikidata\":\"");
        relations.add(",wikidata=");
        relations.add("Twikidata=");
        writeLines(runDir.resolve(FilterFiles.FEATURE_PATTERNS), features);
        writeLines(runDir.resolve(FilterFiles.RELATION_PATTERNS), relations);
    }

    private static OsmType type(char prefix) {
        for (OsmType type : OsmType.values()) {
            if (type.prefix() == prefix) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown feature ID prefix: " + prefix);
    }

    /** Not {@code Files.write}, which would end lines with the platform's separator. */
    private static void writeLines(Path file, List<String> lines) {
        try {
            Files.writeString(file, String.join("\n", lines) + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }
}
