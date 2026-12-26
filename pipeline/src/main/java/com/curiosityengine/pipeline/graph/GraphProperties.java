package com.curiosityengine.pipeline.graph;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Settings for the curated graph build ({@code curiosity.graph.*}).
 *
 * @param nearbyK       most "nearby" edges created from one place
 * @param nearbyRadiusM how far, in metres, a place may be from another to count as nearby
 * @param studioTypes   Wikidata types (P31) of studios, where music is recorded and not played to an audience
 * @param writtenHooks  the file of written hooks (ADR 0011)
 */
@ConfigurationProperties("curiosity.graph")
public record GraphProperties(
        @DefaultValue("8") int nearbyK,
        @DefaultValue("1500") double nearbyRadiusM,
        @DefaultValue List<String> studioTypes,
        Resource writtenHooks) {

    public GraphProperties {
        if (nearbyK <= 0) {
            throw new IllegalArgumentException("curiosity.graph.nearby-k must be > 0");
        }
        if (!(nearbyRadiusM > 0)) {
            throw new IllegalArgumentException("curiosity.graph.nearby-radius-m must be > 0");
        }
        studioTypes = List.copyOf(studioTypes);
    }
}
