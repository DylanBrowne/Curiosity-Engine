package com.curiosityengine.pipeline.osm;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Settings for the {@code enrich-osm} job ({@code curiosity.osm.*}).
 *
 * @param cacheDir          where downloaded extracts are kept
 * @param downloadTimeout   limit for one attempt at downloading an extract
 * @param filterCommand     program that narrows an extract down to the features we need, one entry
 *                          per word. The words in braces are placeholders, filled in for each run.
 *                          It is a setting so that a host with osmium installed can do without Docker.
 * @param filterTimeout     limit for that program
 * @param maxDistanceM      a feature farther than this from its place, in metres, is doubtful
 * @param outlineToleranceM how far outside a feature's outline, in metres, its place may lie before
 *                          the two are reported as disagreeing. It also breaks a tie for the main feature:
 *                          if outline and sources do not decide, one within this distance is preferred.
 * @param genericNameWords  words that many places have in their name, such as {@code park}, so that two names which
 *                          share only these do not mean the same place
 * @param nameReview        the file with what a person decided about matches, one line for each place and feature
 */
@ConfigurationProperties("curiosity.osm")
record OsmProperties(
        @DefaultValue(".osm-cache") Path cacheDir,
        @DefaultValue("30m") Duration downloadTimeout,
        @DefaultValue({
            "docker", "run", "--rm", "--pull=never", "--network=none", "-v", "{cacheDir}:/data",
            "curiosity-osmium", "timeout", "--kill-after=10", "{timeoutSeconds}",
            "filter-extract", "/data/{extract}", "/data/{runDir}"
        }) List<String> filterCommand,
        @DefaultValue("15m") Duration filterTimeout,
        @DefaultValue("10000") double maxDistanceM,
        @DefaultValue("250") double outlineToleranceM,
        Set<String> genericNameWords,
        Resource nameReview) {

    OsmProperties {
        requirePositive("download-timeout", downloadTimeout);
        if (filterCommand == null || filterCommand.isEmpty()) {
            throw new IllegalArgumentException("curiosity.osm.filter-command must not be empty");
        }
        filterCommand = List.copyOf(filterCommand);
        requirePositive("filter-timeout", filterTimeout);
        requirePositive("max-distance-m", maxDistanceM);
        requirePositive("outline-tolerance-m", outlineToleranceM);
        genericNameWords = genericNameWords == null ? Set.of() : Set.copyOf(genericNameWords);
    }

    private static void requirePositive(String setting, Duration value) {
        if (value == null || !value.isPositive()) {
            throw new IllegalArgumentException("curiosity.osm." + setting + " must be > 0");
        }
    }

    private static void requirePositive(String setting, double value) {
        if (!(value > 0)) { // written this way round so that NaN is rejected too
            throw new IllegalArgumentException("curiosity.osm." + setting + " must be > 0");
        }
    }
}
