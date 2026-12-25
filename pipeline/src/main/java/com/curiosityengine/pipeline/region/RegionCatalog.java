package com.curiosityengine.pipeline.region;

import java.util.TreeSet;
import org.springframework.stereotype.Component;

/** Looks up configured regions by code. */
@Component
public class RegionCatalog {

    private final RegionProperties properties;

    public RegionCatalog(RegionProperties properties) {
        this.properties = properties;
    }

    /** @throws IllegalArgumentException if {@code code} is not configured; the message lists the known codes */
    public Region get(String code) {
        RegionProperties.RegionConfig config = properties.regions().get(code);
        if (config == null) {
            throw new IllegalArgumentException("Unknown region '%s'. Known regions: %s"
                    .formatted(code, String.join(", ", new TreeSet<>(properties.regions().keySet()))));
        }
        return new Region(code, config.displayName(), config.bounds(), config.tileDegrees(), config.osmExtractUrl(),
                config.openLibraryPlaceSuffix(), config.commonNameWords());
    }
}
