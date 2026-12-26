package com.curiosityengine.pipeline.region;

import java.net.URI;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Binds {@code curiosity.regions.<code>} entries from application.yml. */
@ConfigurationProperties("curiosity")
public record RegionProperties(Map<String, RegionConfig> regions) {

    public RegionProperties {
        regions = regions == null ? Map.of() : Map.copyOf(regions);
    }

    /**
     * @param osmExtractUrl          optional; null for a region without an OpenStreetMap extract
     * @param openLibraryPlaceSuffix optional; null for a region without an Open Library place suffix
     * @param commonNameWords        optional; see {@link Region}
     */
    public record RegionConfig(String displayName, BoundingBox bounds, double tileDegrees, URI osmExtractUrl,
            String openLibraryPlaceSuffix, Set<String> commonNameWords) {}
}
