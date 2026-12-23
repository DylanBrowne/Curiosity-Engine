package com.curiosityengine.pipeline.osm;

import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads one line of osmium's GeoJSON export. The line comes from our own filter step, so anything
 * unexpected means a broken or cut-off file and is an error, never something to skip.
 */
@Component
class GeoJsonLineParser {

    /** Properties that osmium adds. They are not tags. */
    private static final Set<String> ATTRIBUTES = Set.of("@type", "@id", "@version", "@timestamp");

    private final ObjectMapper mapper;

    GeoJsonLineParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** @throws IllegalStateException if the line is not a feature we understand */
    OsmFeature parse(String line) {
        JsonNode feature;
        try {
            feature = mapper.readTree(line);
        } catch (JacksonException e) {
            throw new IllegalStateException(message("not JSON (" + excerpt(e.getOriginalMessage()) + ")", line), e);
        }
        JsonNode properties = feature.path("properties");
        JsonNode id = properties.path("@id");
        JsonNode version = properties.path("@version");
        if (!"Feature".equals(feature.path("type").asString("")) || !id.isIntegralNumber()
                || !id.canConvertToLong() || id.asLong() <= 0 || !version.isIntegralNumber()
                || !version.canConvertToInt()) {
            throw bad("not an OpenStreetMap feature", line);
        }
        OsmType type = type(properties.path("@type").asString(""), line);

        SortedMap<String, String> tags = new TreeMap<>();
        for (Map.Entry<String, JsonNode> property : properties.properties()) {
            if (!ATTRIBUTES.contains(property.getKey())) {
                if (!property.getValue().isString()) {
                    throw bad("tag value that is not text", line);
                }
                tags.put(property.getKey(), property.getValue().asString());
            }
        }

        JsonNode geometry = feature.path("geometry");
        Shape shape = shape(geometry, line);
        return new OsmFeature(type.prefix() + Long.toString(id.asLong()), type, id.asLong(), version.asInt(), tags,
                shape, shape == Shape.NONE ? null : mapper.writeValueAsString(geometry), line);
    }

    private static OsmType type(String name, String line) {
        for (OsmType type : OsmType.values()) {
            if (type.osmName().equals(name)) {
                return type;
            }
        }
        throw bad("unknown object type \"" + name + "\"", line);
    }

    /** A null geometry is what {@link OplRelationParser} writes for a relation that has none. */
    private static Shape shape(JsonNode geometry, String line) {
        if (geometry.isNull()) {
            return Shape.NONE;
        }
        String type = geometry.path("type").asString("");
        return switch (type) {
            case "MultiPolygon" -> Shape.AREA;
            case "LineString" -> Shape.LINE;
            case "Point" -> Shape.POINT;
            default -> throw bad("unknown geometry type \"" + type + "\"", line);
        };
    }

    private static IllegalStateException bad(String reason, String line) {
        return new IllegalStateException(message(reason, line));
    }

    private static String message(String reason, String line) {
        return reason + ": " + excerpt(line);
    }

    /** The first 200 characters, which is as much of a bad input as an error message shows. */
    static String excerpt(String text) {
        return text.substring(0, Math.min(200, text.length()));
    }
}
