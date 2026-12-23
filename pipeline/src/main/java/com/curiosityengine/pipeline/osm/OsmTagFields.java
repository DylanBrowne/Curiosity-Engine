package com.curiosityengine.pipeline.osm;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The values we take from a feature's tags, cleaned. A field is null if there is nothing usable. */
record OsmTagFields(String name, String openingHours, String website, String wheelchair, String housenumber,
        String street, String unit, String city, String state, String postcode) {

    private static final Set<String> WHEELCHAIR_VALUES = Set.of("yes", "no", "limited", "designated");

    /** Two addresses in one value parse as one URI, which would be a dead link. */
    private static final Pattern SECOND_ADDRESS = Pattern.compile(";\\s*https?://", Pattern.CASE_INSENSITIVE);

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
