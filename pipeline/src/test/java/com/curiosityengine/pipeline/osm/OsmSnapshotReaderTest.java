package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class OsmSnapshotReaderTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final String POINT = "{\"type\":\"Point\",\"coordinates\":[1.5,2.5]}";
    private static final String LINE = "{\"type\":\"LineString\",\"coordinates\":[[1.5,2.5],[3.5,4.5]]}";
    private static final String AREA =
            "{\"type\":\"MultiPolygon\",\"coordinates\":[[[[0.5,0.5],[1.5,0.5],[1.5,1.5],[0.5,0.5]]]]}";

    private final OsmSnapshotReader reader =
            new OsmSnapshotReader(new GeoJsonLineParser(MAPPER), new OplRelationParser(MAPPER));

    @TempDir
    Path runDir;

    @BeforeEach
    void snapshotTime() throws IOException {
        write(FilterFiles.SNAPSHOT, "2020-01-02T03:04:05Z");
    }

    @Test
    void mergesBothFiles() throws IOException {
        write(FilterFiles.FEATURES, feature("node", 1, POINT), feature("way", 2, LINE), feature("way", 2, AREA));
        write(FilterFiles.RELATIONS, relation(3, "name=Invented%20%Creek"));

        OsmSnapshot snapshot = reader.read(runDir, f -> true);

        assertThat(snapshot.snapshotAt()).isEqualTo(Instant.parse("2020-01-02T03:04:05Z"));
        assertThat(snapshot.features().keySet()).containsExactly("n1", "r3", "w2");
        assertThat(snapshot.features().get("w2").shape()).isEqualTo(Shape.AREA);
    }

    @Test
    void duplicateShapeRuleDoesNotDependOnFileOrder() throws IOException {
        write(FilterFiles.FEATURES,
                way(1, LINE, "highway", "path"), way(1, AREA, "highway", "path"),
                way(2, AREA, "building", "yes"), way(2, LINE, "building", "yes"));
        write(FilterFiles.RELATIONS);

        OsmSnapshot snapshot = reader.read(runDir, f -> true);

        // The path keeps its line and the building its area. Both are checked at once, so a failure shows both.
        assertThat(snapshot.features().values()).extracting(OsmFeature::featureId, OsmFeature::shape)
                .containsExactly(tuple("w1", Shape.LINE), tuple("w2", Shape.AREA));
    }

    @Test
    void drawnRelationWinsOverTextRelation() throws IOException {
        write(FilterFiles.FEATURES, feature("relation", 3, AREA));
        write(FilterFiles.RELATIONS, relation(3, "name=a"));

        assertThat(reader.read(runDir, f -> true).features().get("r3").shape()).isEqualTo(Shape.AREA);
        assertThat(reader.read(runDir, f -> f.shape() == Shape.NONE).features()).isEmpty();
    }

    @Test
    void unwantedFeaturesAreDropped() throws IOException {
        write(FilterFiles.FEATURES, feature("node", 1, POINT), feature("node", 2, POINT));
        write(FilterFiles.RELATIONS, relation(3, "name=a"), relation(4, "name=a"));

        OsmSnapshot snapshot = reader.read(runDir, f -> f.osmId() % 2 == 0);

        assertThat(snapshot.features().keySet()).containsExactly("n2", "r4");
    }

    @Test
    void untaggedRelationIsDropped() throws IOException {
        write(FilterFiles.FEATURES,
                "{\"type\":\"Feature\",\"geometry\":" + POINT
                        + ",\"properties\":{\"@type\":\"node\",\"@id\":1,\"@version\":1,\"@timestamp\":0}}");
        write(FilterFiles.RELATIONS, relation(3, ""));

        assertThat(reader.read(runDir, f -> true).features()).isEmpty();
    }

    @Test
    void badSnapshotTimeFails() throws IOException {
        write(FilterFiles.FEATURES);
        write(FilterFiles.RELATIONS);
        write(FilterFiles.SNAPSHOT, "yesterday");

        assertThatThrownBy(() -> reader.read(runDir, f -> true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(FilterFiles.SNAPSHOT)
                .hasMessageContaining("yesterday");
    }

    @Test
    void badLineNamesTheFileAndLineNumber() throws IOException {
        write(FilterFiles.FEATURES, feature("node", 1, POINT), "{\"type\":\"Feat");
        write(FilterFiles.RELATIONS);

        assertThatThrownBy(() -> reader.read(runDir, f -> true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(FilterFiles.FEATURES + " line 2")
                .hasMessageContaining("{\"type\":\"Feat");

        write(FilterFiles.FEATURES);
        write(FilterFiles.RELATIONS, "r1 v");

        assertThatThrownBy(() -> reader.read(runDir, f -> true))
                .hasMessageContaining(FilterFiles.RELATIONS + " line 1")
                .hasMessageContaining("r1 v");
    }

    private void write(String file, String... lines) throws IOException {
        Files.write(runDir.resolve(file), Arrays.asList(lines));
    }

    private static String feature(String type, long id, String geometry) {
        return "{\"type\":\"Feature\",\"geometry\":" + geometry + ",\"properties\":{\"@type\":\"" + type
                + "\",\"@id\":" + id + ",\"@version\":1,\"@timestamp\":0,\"name\":\"a\"}}";
    }

    private static String way(long id, String geometry, String key, String value) {
        return "{\"type\":\"Feature\",\"geometry\":" + geometry + ",\"properties\":{\"@type\":\"way\",\"@id\":"
                + id + ",\"@version\":1,\"@timestamp\":0,\"" + key + "\":\"" + value + "\"}}";
    }

    private static String relation(long id, String tags) {
        return "r" + id + " v1 dV c0 t i0 u T" + tags + " Mw1@";
    }
}
