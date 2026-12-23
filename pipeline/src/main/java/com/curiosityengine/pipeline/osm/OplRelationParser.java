package com.curiosityengine.pipeline.osm;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads a relation in osmium's text format (OPL). Such a relation has no geometry. It is turned into
 * the same GeoJSON that osmium writes for drawn features, so that the rest of the program and the raw
 * table know only one format.
 */
@Component
class OplRelationParser {

    private final ObjectMapper mapper;
    private final GeoJsonLineParser geoJson;

    OplRelationParser(ObjectMapper mapper) {
        this.mapper = mapper;
        this.geoJson = new GeoJsonLineParser(mapper);
    }

    /** @throws IllegalStateException if the line is not a whole relation */
    OsmFeature parse(String line) {
        try {
            return geoJson.parse(toGeoJson(line));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new IllegalStateException("not an OPL relation (" + e.getMessage() + "): "
                    + GeoJsonLineParser.excerpt(line), e);
        }
    }

    /** A line is fields separated by spaces, each starting with the letter that says what it is. */
    private String toGeoJson(String line) {
        Map<Character, String> fields = new HashMap<>();
        for (String field : line.split(" ")) {
            if (!field.isEmpty()) {
                fields.put(field.charAt(0), field.substring(1));
            }
        }
        // The member list is the last field. It is not used, but without it the line was cut off.
        for (char required : new char[] {'r', 'v', 't', 'T', 'M'}) {
            if (!fields.containsKey(required)) {
                throw new IllegalArgumentException("no " + required + " field");
            }
        }
        String time = fields.get('t');
        long id = Long.parseLong(fields.get('r'));
        if (id <= 0) {
            throw new IllegalArgumentException("ID is not positive");
        }

        ObjectNode feature = mapper.createObjectNode();
        feature.put("type", "Feature");
        feature.putNull("geometry");
        ObjectNode properties = feature.putObject("properties");
        properties.put("@type", OsmType.RELATION.osmName());
        properties.put("@id", id);
        properties.put("@version", Integer.parseInt(fields.get('v')));
        properties.put("@timestamp", time.isEmpty() ? 0 : Instant.parse(time).getEpochSecond());
        // osmium export drops a tag that is named like one of its own fields, such as "@id". Doing the same
        // here keeps the tag from replacing the field.
        Map<String, String> tags = tags(fields.get('T'));
        tags.keySet().removeIf(properties::has);
        tags.forEach(properties::put);
        return mapper.writeValueAsString(feature);
    }

    /** The tags in the order of the file, which is the order osmium uses in its GeoJSON too. */
    private static Map<String, String> tags(String field) {
        Map<String, String> tags = new LinkedHashMap<>();
        if (field.isEmpty()) {
            return tags;
        }
        for (String tag : field.split(",", -1)) {
            int equals = tag.indexOf('=');
            if (equals < 0) {
                throw new IllegalArgumentException("tag without \"=\"");
            }
            tags.put(unescape(tag.substring(0, equals)), unescape(tag.substring(equals + 1)));
        }
        return tags;
    }

    /** OPL writes a character that would break the format as its hex code point between two percent signs. */
    private static String unescape(String text) {
        StringBuilder plain = new StringBuilder();
        int done = 0;
        for (int start = text.indexOf('%'); start >= 0; start = text.indexOf('%', done)) {
            int end = text.indexOf('%', start + 1);
            if (end < 0) {
                throw new IllegalArgumentException("unfinished escape");
            }
            plain.append(text, done, start).appendCodePoint(Integer.parseInt(text.substring(start + 1, end), 16));
            done = end + 1;
        }
        return plain.append(text.substring(done)).toString();
    }
}
