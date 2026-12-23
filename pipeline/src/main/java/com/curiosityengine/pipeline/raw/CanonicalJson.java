package com.curiosityengine.pipeline.raw;

import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One spelling for each JSON content, so that two answers can be compared by hash: object fields sorted at
 * every level. Arrays keep their order, because it carries meaning.
 */
final class CanonicalJson {

    private CanonicalJson() {}

    static String of(ObjectMapper mapper, String json) {
        return mapper.writeValueAsString(sorted(mapper, mapper.readTree(json)));
    }

    private static JsonNode sorted(ObjectMapper mapper, JsonNode node) {
        if (node.isObject()) {
            ObjectNode object = mapper.createObjectNode();
            for (String name : new TreeSet<>(node.propertyNames())) {
                object.set(name, sorted(mapper, node.get(name)));
            }
            return object;
        }
        if (node.isArray()) {
            ArrayNode array = mapper.createArrayNode();
            node.forEach(element -> array.add(sorted(mapper, element)));
            return array;
        }
        return node;
    }
}
