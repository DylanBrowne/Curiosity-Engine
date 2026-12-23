package com.curiosityengine.pipeline.osm;

/** The three kinds of OpenStreetMap object. Their numbers overlap, so an ID needs the kind as well. */
enum OsmType {
    NODE('n', "node"),
    WAY('w', "way"),
    RELATION('r', "relation");

    private final char prefix;
    private final String osmName;

    OsmType(char prefix, String osmName) {
        this.prefix = prefix;
        this.osmName = osmName;
    }

    /** The letter a feature ID starts with. */
    char prefix() {
        return prefix;
    }

    /** The name OpenStreetMap uses, as in {@code openstreetmap.org/way/1}. */
    String osmName() {
        return osmName;
    }
}
