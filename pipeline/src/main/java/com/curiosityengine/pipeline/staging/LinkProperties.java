package com.curiosityengine.pipeline.staging;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The whitelist of Wikidata properties whose item values become links, and the edge type each one
 * maps to. Hub-like properties (country, located in, heritage designation, religion) are left out
 * on purpose: they would connect thousands of places to one node and say little about any of them.
 */
public final class LinkProperties {

    /** Property to edge type, in a fixed order so parser output is deterministic. */
    public static final Map<String, String> EDGE_TYPES = edgeTypes();

    private LinkProperties() {}

    private static Map<String, String> edgeTypes() {
        Map<String, String> types = new LinkedHashMap<>();
        types.put("P84", "architect");
        types.put("P149", "architectural_style");
        types.put("P138", "named_after");
        types.put("P361", "part_of");
        types.put("P547", "commemorates");
        types.put("P921", "main_subject");
        types.put("P170", "creator");
        types.put("P136", "genre");
        return Collections.unmodifiableMap(types);
    }
}
