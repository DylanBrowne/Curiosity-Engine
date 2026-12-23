package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class GeoJsonLineParserTest {

    private final GeoJsonLineParser parser = new GeoJsonLineParser(JsonMapper.builder().build());

    @Test
    void parsesPointLineAndArea() {
        String pointLine = line("node", "\"type\":\"Point\",\"coordinates\":[10.5,20.25]");

        OsmFeature point = parser.parse(pointLine);
        OsmFeature line = parser.parse(line("way", "\"type\":\"LineString\",\"coordinates\":[[1.5,2.5],[3.5,4.5]]"));
        OsmFeature area = parser.parse(line("relation",
                "\"type\":\"MultiPolygon\",\"coordinates\":[[[[0.5,0.5],[1.5,0.5],[1.5,1.5],[0.5,0.5]]]]"));

        assertThat(point.featureId()).isEqualTo("n7");
        assertThat(point.type()).isEqualTo(OsmType.NODE);
        assertThat(point.osmId()).isEqualTo(7);
        assertThat(point.version()).isEqualTo(3);
        assertThat(point.tags()).containsExactlyEntriesOf(Map.of("name", "Invented Hall"));
        assertThat(point.shape()).isEqualTo(Shape.POINT);
        assertThat(point.geometry()).isEqualTo("{\"type\":\"Point\",\"coordinates\":[10.5,20.25]}");
        assertThat(point.payload()).isEqualTo(pointLine);
        assertThat(line.featureId()).isEqualTo("w7");
        assertThat(line.shape()).isEqualTo(Shape.LINE);
        assertThat(area.featureId()).isEqualTo("r7");
        assertThat(area.shape()).isEqualTo(Shape.AREA);
    }

    @Test
    void unknownGeometryTypeFails() {
        String text = line("way", "\"type\":\"Polygon\",\"coordinates\":[]");

        assertThatThrownBy(() -> parser.parse(text))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Polygon")
                .hasMessageContaining(text);
    }

    @Test
    void truncatedLineFails() {
        String whole = line("node", "\"type\":\"Point\",\"coordinates\":[10.5,20.25]");
        String cut = whole.substring(0, whole.length() - 20);

        assertThatThrownBy(() -> parser.parse(cut))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(cut)
                .hasMessageContaining("Unexpected end-of-input")
                .hasCauseInstanceOf(JacksonException.class);
    }

    @Test
    void valuesOutOfRangeOrOfTheWrongKindFail() {
        String good = line("node", "\"type\":\"Point\",\"coordinates\":[10.5,20.25]");

        for (String text : new String[] {
                good.replace("\"@id\":7", "\"@id\":99999999999999999999"),
                good.replace("\"@id\":7", "\"@id\":0"),
                good.replace("\"@id\":7", "\"@id\":-7"),
                good.replace("\"@version\":3", "\"@version\":3000000000"),
                good.replace("\"Invented Hall\"", "5"),
                good.replace("\"Invented Hall\"", "null"),
                good.replace("\"Invented Hall\"", "{\"a\":1}")}) {
            assertThatThrownBy(() -> parser.parse(text))
                    .isExactlyInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(text.substring(0, 100));
        }
    }

    @Test
    void failureShowsOnlyTheStartOfALongLine() {
        String text = "x".repeat(200) + "y".repeat(50);

        assertThatThrownBy(() -> parser.parse(text))
                .hasMessageContaining("x".repeat(200))
                .hasMessageNotContaining("xy");
    }

    private static String line(String type, String geometry) {
        return "{\"type\":\"Feature\",\"geometry\":{" + geometry + "},\"properties\":{\"@type\":\"" + type
                + "\",\"@id\":7,\"@version\":3,\"@timestamp\":1700000000,\"name\":\"Invented Hall\"}}";
    }
}
