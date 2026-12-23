package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class OsmFeatureTest {

    @Test
    void wikidataQidsFromMessyTags() {
        assertThat(feature(Shape.POINT, Map.of("wikidata", "Q1; Q2;;q3;yes")).wikidataQids())
                .containsExactly("Q1", "Q2");
        assertThat(feature(Shape.POINT, Map.of()).wikidataQids()).isEmpty();
    }

    @Test
    void withoutGeometryKeepsTagsAndPayload() {
        OsmFeature area = feature(Shape.AREA, Map.of("name", "a"));

        OsmFeature bare = area.withoutGeometry();

        assertThat(bare.shape()).isEqualTo(Shape.NONE);
        assertThat(bare.geometry()).isNull();
        assertThat(bare.tags()).isEqualTo(area.tags());
        assertThat(bare.payload()).isEqualTo(area.payload());
        assertThat(bare.featureId()).isEqualTo(area.featureId());
    }

    @Test
    void areaWinsOverLine() {
        assertPreferred(Shape.AREA, Map.of("building", "yes"));
    }

    @Test
    void loopTrailKeepsItsLine() {
        assertPreferred(Shape.LINE, Map.of("highway", "path"));
        assertPreferred(Shape.LINE, Map.of("railway", "rail"));
        assertPreferred(Shape.LINE, Map.of("waterway", "stream"));
        assertPreferred(Shape.LINE, Map.of("barrier", "wall"));
    }

    @Test
    void linearWithAreaYesKeepsArea() {
        assertPreferred(Shape.AREA, Map.of("highway", "pedestrian", "area", "yes"));
    }

    @Test
    void preferredDoesNotDependOnArgumentOrderForTheSameShape() {
        OsmFeature a = feature(Shape.AREA, Map.of(), "{\"a\":1}");
        OsmFeature b = feature(Shape.AREA, Map.of(), "{\"b\":1}");

        assertThat(OsmFeature.preferred(a, b)).isEqualTo(OsmFeature.preferred(b, a));
    }

    private static void assertPreferred(Shape expected, Map<String, String> tags) {
        OsmFeature area = feature(Shape.AREA, tags);
        OsmFeature line = feature(Shape.LINE, tags);

        assertThat(OsmFeature.preferred(area, line).shape()).isEqualTo(expected);
        assertThat(OsmFeature.preferred(line, area).shape()).isEqualTo(expected);
    }

    private static OsmFeature feature(Shape shape, Map<String, String> tags) {
        return feature(shape, tags, "{\"shape\":\"" + shape + "\"}");
    }

    private static OsmFeature feature(Shape shape, Map<String, String> tags, String payload) {
        return new OsmFeature("w1", OsmType.WAY, 1, 1, new TreeMap<>(tags), shape, "{}", payload);
    }
}
