package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class OplRelationParserTest {

    private final OplRelationParser parser = new OplRelationParser(JsonMapper.builder().build());

    @Test
    void decodesOplEscapes() {
        OsmFeature feature = parser.parse(
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname=Ruisseau%20%é%2c%%20%50%25%%20%%3d%%20%x Mw1@");

        assertThat(feature.tags()).containsEntry("name", "Ruisseau é, 50% = x").hasSize(1);
    }

    @Test
    void oplRelationHasNoGeometry() {
        OsmFeature feature = parser.parse(
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Twaterway=stream,name=Invented%20%Creek Mw1@,w2@outer");

        assertThat(feature.featureId()).isEqualTo("r5");
        assertThat(feature.type()).isEqualTo(OsmType.RELATION);
        assertThat(feature.osmId()).isEqualTo(5);
        assertThat(feature.version()).isEqualTo(2);
        assertThat(feature.shape()).isEqualTo(Shape.NONE);
        assertThat(feature.geometry()).isNull();
        assertThat(feature.payload()).isEqualTo("{\"type\":\"Feature\",\"geometry\":null,\"properties\":{"
                + "\"@type\":\"relation\",\"@id\":5,\"@version\":2,\"@timestamp\":1577836800,"
                + "\"waterway\":\"stream\",\"name\":\"Invented Creek\"}}");
        assertThat(new GeoJsonLineParser(JsonMapper.builder().build()).parse(feature.payload())).isEqualTo(feature);
    }

    @ParameterizedTest
    @ValueSource(strings = {"type=way", "id=9", "version=9", "timestamp=9"})
    void tagNamedLikeAnOsmiumAttributeIsDropped(String tag) {
        OsmFeature feature = parser.parse(
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname=Invented,%40%" + tag + ",waterway=stream Mw1@");

        assertThat(feature.featureId()).isEqualTo("r5");
        assertThat(feature.type()).isEqualTo(OsmType.RELATION);
        assertThat(feature.osmId()).isEqualTo(5);
        assertThat(feature.version()).isEqualTo(2);
        assertThat(feature.tags()).isEqualTo(Map.of("name", "Invented", "waterway", "stream"));
        assertThat(feature.payload()).isEqualTo("{\"type\":\"Feature\",\"geometry\":null,\"properties\":{"
                + "\"@type\":\"relation\",\"@id\":5,\"@version\":2,\"@timestamp\":1577836800,"
                + "\"name\":\"Invented\",\"waterway\":\"stream\"}}");
    }

    @Test
    void emptyTimeAndEmptyTagsAreAccepted() {
        OsmFeature feature = parser.parse("r5 v2 dV c0 t i0 u T M");

        assertThat(feature.tags()).isEmpty();
        assertThat(feature.payload()).contains("\"@timestamp\":0");
    }

    @Test
    void cutOrMalformedLineFails() {
        for (String line : new String[] {
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname=Invented",
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname=a%20 M",
                "r5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname M",
                "w5 v2 dV c0 t2020-01-01T00:00:00Z i0 u Tname=a M",
                "r0 v2 dV c0 t i0 u Tname=a M",
                "r-5 v2 dV c0 t i0 u Tname=a M",
                "r99999999999999999999 v2 dV c0 t i0 u Tname=a M",
                "r5 v3000000000 dV c0 t i0 u Tname=a M"}) {
            assertThatThrownBy(() -> parser.parse(line))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(line);
        }
    }
}
