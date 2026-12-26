package com.curiosityengine.pipeline.osm;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The values we take from a feature's tags, cleaned. A field is null if there is nothing usable. */
record OsmTagFields(String name, String openingHours, String website, String wheelchair, String housenumber,
        String street, String unit, String city, String state, String postcode) {

    private static final Set<String> WHEELCHAIR_VALUES = Set.of("yes", "no", "limited", "designated");

    /** Two addresses in one value parse as one URI, which would be a dead link. */
    private static final Pattern SECOND_ADDRESS = Pattern.compile(";\\s*https?://", Pattern.CASE_INSENSITIVE);

    /** The keys under which a feature says what it is called today. */
    private static final List<String> CURRENT_NAME_KEYS = List.of("name", "alt_name", "official_name", "short_name",
            "loc_name", "name:en", "alt_name_1", "name_1", "bridge:name", "official_name:en", "alt_name:en");

    /** The keys under which it says what it, or what stood there, was called before. */
    private static final List<String> OLD_NAME_KEYS =
            List.of("old_name", "old_name:en", "was:name", "former_name", "disused:name");

    static List<String> currentNames(Map<String, String> tags) {
        return names(tags, CURRENT_NAME_KEYS);
    }

    static List<String> oldNames(Map<String, String> tags) {
        return names(tags, OLD_NAME_KEYS);
    }

    /** A value can hold several names, separated by semicolons. */
    private static List<String> names(Map<String, String> tags, List<String> keys) {
        return keys.stream()
                .flatMap(key -> Arrays.stream(tags.getOrDefault(key, "").split(";")))
                .map(String::strip)
                .filter(name -> !name.isEmpty())
                .distinct()
                .toList();
    }

    /** Whether there is anything that helps with a visit. Opening hours alone say too little to count. */
    boolean hasVisitInfo() {
        return website != null || wheelchair != null || street != null;
    }

    static OsmTagFields from(Map<String, String> tags) {
        String website = webAddress(text(tags, "website"));
        if (website == null) {
            website = webAddress(text(tags, "contact:website"));
        }
        String wheelchair = text(tags, "wheelchair");
        return new OsmTagFields(
                text(tags, "name"),
                text(tags, "opening_hours"),
                website,
                wheelchair != null && WHEELCHAIR_VALUES.contains(wheelchair) ? wheelchair : null,
                text(tags, "addr:housenumber"),
                text(tags, "addr:street"),
                text(tags, "addr:unit"),
                text(tags, "addr:city"),
                text(tags, "addr:state"),
                text(tags, "addr:postcode"));
    }

    private static String text(Map<String, String> tags, String key) {
        String value = tags.getOrDefault(key, "").strip();
        return value.isEmpty() ? null : value;
    }

    /** The value if it is one http or https address with a host, else null. It will be shown as a link. */
    private static String webAddress(String value) {
        if (value == null || SECOND_ADDRESS.matcher(value).find()) {
            return null;
        }
        try {
            URI uri = new URI(value);
            boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return web && uri.getHost() != null ? value : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
