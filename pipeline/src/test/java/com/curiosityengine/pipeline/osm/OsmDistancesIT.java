package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class OsmDistancesIT extends PostgresTestBase {

    /** A block 0.01 degrees on each side. Its east edge runs north along longitude -122.30. */
    private static final String BLOCK = """
            {"type":"MultiPolygon","coordinates":[[[[-122.31,47.60],[-122.30,47.60],[-122.30,47.61],\
            [-122.31,47.61],[-122.31,47.60]]]]}""";
    /** The same corners in an order that makes the outline cross itself. It has the same east edge. */
    private static final String CROSSING_ITSELF = """
            {"type":"MultiPolygon","coordinates":[[[[-122.31,47.60],[-122.30,47.61],[-122.30,47.60],\
            [-122.31,47.61],[-122.31,47.60]]]]}""";
    private static final double EAST_EDGE = -122.30;
    private static final double MIDDLE = 47.605;
    private static final Offset<Double> HALF_A_METRE = within(0.5);

    @Autowired OsmDistances osmDistances;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private final Map<String, OsmFeature> features = new HashMap<>();
    private final List<CandidateLink> links = new ArrayList<>();
    private StagingFixtures staging;
    private long runId;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        runId = runs.start("enrich-osm", null);
    }

    @Test
    void zeroInsideAnOutline() {
        staging.place("Q1", MIDDLE, -122.305, runId);
        feature("w1", Shape.AREA, BLOCK);
        link("Q1", "w1");

        assertThat(measure().distances()).isEqualTo(Map.of(key("Q1", "w1"), 0.0));
    }

    @Test
    void distanceToNearestEdge() {
        placeEastOf("Q1", MIDDLE, EAST_EDGE, 249);
        placeEastOf("Q2", MIDDLE, EAST_EDGE, 251);
        feature("w1", Shape.AREA, BLOCK);
        link("Q1", "w1");
        link("Q2", "w1");

        Map<LinkKey, Double> distances = measure().distances();

        assertThat(distances).containsOnlyKeys(key("Q1", "w1"), key("Q2", "w1"));
        assertThat(distances.get(key("Q1", "w1"))).isCloseTo(249, HALF_A_METRE);
        assertThat(distances.get(key("Q2", "w1"))).isCloseTo(251, HALF_A_METRE);
    }

    @Test
    void distanceToAPoint() {
        placeEastOf("Q1", MIDDLE, EAST_EDGE, 9_999);
        placeEastOf("Q2", MIDDLE, EAST_EDGE, 10_001);
        feature("n1", Shape.POINT, "{\"type\":\"Point\",\"coordinates\":[-122.30,47.605]}");
        link("Q1", "n1");
        link("Q2", "n1");

        Map<LinkKey, Double> distances = measure().distances();

        assertThat(distances).containsOnlyKeys(key("Q1", "n1"), key("Q2", "n1"));
        assertThat(distances.get(key("Q1", "n1"))).isCloseTo(9_999, HALF_A_METRE);
        assertThat(distances.get(key("Q2", "n1"))).isCloseTo(10_001, HALF_A_METRE);
    }

    @Test
    void distanceToALine() {
        placeEastOf("Q1", MIDDLE, EAST_EDGE, 400);
        feature("w1", Shape.LINE, "{\"type\":\"LineString\",\"coordinates\":[[-122.30,47.60],[-122.30,47.61]]}");
        link("Q1", "w1");

        assertThat(measure().distances().get(key("Q1", "w1"))).isCloseTo(400, HALF_A_METRE);
    }

    @Test
    void selfCrossingOutlineIsReportedInvalid() {
        staging.place("Q1", MIDDLE, -122.305, runId);
        feature("w1", Shape.AREA, CROSSING_ITSELF);
        feature("w2", Shape.AREA, BLOCK);
        link("Q1", "w1");
        link("Q1", "w2");

        OsmDistances.Result result = measure();

        assertThat(result.invalidFeatureIds()).containsExactly("w1");
        assertThat(result.distances()).containsOnlyKeys(key("Q1", "w1"), key("Q1", "w2"));
    }

    @Test
    void distanceToAnInvalidOutline() {
        placeEastOf("Q1", MIDDLE, EAST_EDGE, 10_001);
        feature("w1", Shape.AREA, CROSSING_ITSELF);
        link("Q1", "w1");

        OsmDistances.Result result = measure();

        assertThat(result.invalidFeatureIds()).containsExactly("w1");
        assertThat(result.distances()).containsOnlyKeys(key("Q1", "w1"));
        assertThat(result.distances().get(key("Q1", "w1"))).isCloseTo(10_001, HALF_A_METRE);
    }

    @Test
    void distanceToAnInvalidOutlineThatIsRepairedToMixedParts() {
        // The block with a spike of no width to the east. PostGIS repairs it to a block and a line.
        double tip = -122.29;
        placeEastOf("Q1", MIDDLE, tip, 400);
        feature("w1", Shape.AREA, """
                {"type":"MultiPolygon","coordinates":[[[[-122.31,47.60],[-122.30,47.60],[-122.30,47.605],\
                [-122.29,47.605],[-122.30,47.605],[-122.30,47.61],[-122.31,47.61],[-122.31,47.60]]]]}""");
        link("Q1", "w1");

        OsmDistances.Result result = measure();

        assertThat(result.invalidFeatureIds()).containsExactly("w1");
        assertThat(result.distances()).containsOnlyKeys(key("Q1", "w1"));
        assertThat(result.distances().get(key("Q1", "w1"))).isCloseTo(400, HALF_A_METRE);
    }

    @Test
    void featureWithoutGeometryHasNoDistance() {
        staging.place("Q1", MIDDLE, -122.305, runId);
        feature("r1", Shape.NONE, null);
        feature("w1", Shape.AREA, BLOCK);
        link("Q1", "r1");
        link("Q1", "w1");

        OsmDistances.Result result = measure();

        assertThat(result.invalidFeatureIds()).isEmpty();
        assertThat(result.distances()).containsOnlyKeys(key("Q1", "w1"));
    }

    @Test
    void emptyShapeHasNoDistance() {
        // PostGIS calls an empty shape valid, but its distance to anything is null.
        staging.place("Q1", MIDDLE, -122.305, runId);
        feature("w1", Shape.AREA, "{\"type\":\"MultiPolygon\",\"coordinates\":[]}");
        link("Q1", "w1");

        assertThat(measure()).isEqualTo(new OsmDistances.Result(Set.of(), Map.of()));
    }

    @Test
    void emptyInputGivesAnEmptyResult() {
        assertThat(measure()).isEqualTo(new OsmDistances.Result(Set.of(), Map.of()));
    }

    @Test
    void measuringAgainGivesExactlyTheSameResult() {
        // More than one batch, one feature with many links and one place with many links.
        feature("w1", Shape.AREA, BLOCK);
        placeEastOf("Q1", MIDDLE, EAST_EDGE, 777);
        link("Q1", "w1");
        for (int i = 2; i <= 40; i++) {
            placeEastOf("Q" + i, MIDDLE + i * 0.001, EAST_EDGE, 100 * i);
            link("Q" + i, "w1");
        }
        for (int i = 1; i <= 501; i++) {
            feature("n" + i, Shape.POINT, "{\"type\":\"Point\",\"coordinates\":[" + (-122.2 - i * 0.0007) + ",47.7]}");
            link("Q1", "n" + i);
        }

        OsmDistances.Result first = measure();

        assertThat(first.distances()).hasSize(541);
        assertThat(measure()).isEqualTo(first);
    }

    private OsmDistances.Result measure() {
        return osmDistances.measure(features, links);
    }

    private void placeEastOf(String qid, double latitude, double longitude, double metres) {
        Map<String, Object> point = jdbc.sql("""
                select ST_Y(p::geometry) as lat, ST_X(p::geometry) as lon
                from ST_Project(ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :metres, radians(90)) as p""")
                .param("lat", latitude).param("lon", longitude).param("metres", metres)
                .query().singleRow();
        staging.place(qid, (Double) point.get("lat"), (Double) point.get("lon"), runId);
    }

    private void feature(String id, Shape shape, String geometry) {
        OsmType type = switch (id.charAt(0)) {
            case 'n' -> OsmType.NODE;
            case 'w' -> OsmType.WAY;
            default -> OsmType.RELATION;
        };
        features.put(id, new OsmFeature(id, type, Long.parseLong(id.substring(1)), 1, new TreeMap<>(), shape,
                geometry, "{}"));
    }

    private void link(String qid, String featureId) {
        links.add(new CandidateLink(key(qid, featureId), new TreeSet<>(List.of(FoundBy.OSM_TAG))));
    }

    private static LinkKey key(String qid, String featureId) {
        return new LinkKey(qid, featureId);
    }
}
