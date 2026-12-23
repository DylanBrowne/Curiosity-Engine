package com.curiosityengine.pipeline.osm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * Reads the output files of the filter step. They are read line by line and only wanted features are
 * kept, because a state has far more tagged features than we have places.
 */
@Component
class OsmSnapshotReader {

    private final GeoJsonLineParser geoJson;
    private final OplRelationParser opl;

    OsmSnapshotReader(GeoJsonLineParser geoJson, OplRelationParser opl) {
        this.geoJson = geoJson;
        this.opl = opl;
    }

    /**
     * @param wanted which features to keep. Features without tags are never kept
     * @throws IllegalStateException if a line or the snapshot time cannot be understood
     * @throws UncheckedIOException  if a file cannot be read
     */
    OsmSnapshot read(Path runDir, Predicate<OsmFeature> wanted) {
        Instant snapshotAt = snapshotTime(runDir.resolve(FilterFiles.SNAPSHOT));
        SortedMap<String, OsmFeature> features = new TreeMap<>();
        Set<String> drawnRelations = new HashSet<>();

        readLines(runDir.resolve(FilterFiles.FEATURES), geoJson::parse, feature -> {
            if (feature.type() == OsmType.RELATION) {
                drawnRelations.add(feature.featureId());
            }
            if (!feature.tags().isEmpty() && wanted.test(feature)) {
                features.merge(feature.featureId(), feature, OsmFeature::preferred);
            }
        });
        // The text file repeats the relations that osmium could draw. The drawn one is the better one.
        readLines(runDir.resolve(FilterFiles.RELATIONS), opl::parse, feature -> {
            if (!drawnRelations.contains(feature.featureId()) && !feature.tags().isEmpty() && wanted.test(feature)) {
                features.put(feature.featureId(), feature);
            }
        });
        return new OsmSnapshot(snapshotAt, features);
    }

    private static void readLines(Path file, Function<String, OsmFeature> parser, Consumer<OsmFeature> target) {
        int number = 0;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                number++;
                OsmFeature feature;
                try {
                    feature = parser.apply(line);
                } catch (IllegalStateException e) {
                    throw new IllegalStateException(file.getFileName() + " line " + number + ": " + e.getMessage(), e);
                }
                target.accept(feature);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file + " after line " + number, e);
        }
    }

    private static Instant snapshotTime(Path file) {
        String text;
        try {
            text = Files.readString(file).strip();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalStateException(file.getFileName() + " is not a timestamp: \""
                    + text.substring(0, Math.min(200, text.length())) + "\"", e);
        }
    }
}
