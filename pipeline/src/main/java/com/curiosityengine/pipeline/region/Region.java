package com.curiosityengine.pipeline.region;

import java.net.URI;
import java.util.Set;

/**
 * A geographic area the pipeline ingests.
 *
 * @param code          stable identifier used on the command line and stored on every row, e.g. {@code puget-sound}
 * @param tileDegrees   tile size for splitting discovery queries; shrink it if Wikidata queries time out
 * @param osmExtractUrl address of the latest OpenStreetMap extract covering the region, or null if it has none
 * @param openLibraryPlaceSuffix what Open Library adds to a place name of the region in its subjects, such as
 *                              {@code (wash.)}, or null if the region has none
 * @param commonNameWords words that many places of the region have in their name, such as its cities, so that they do
 *                        not tell one place from another
 */
public record Region(String code, String displayName, BoundingBox bounds, double tileDegrees, URI osmExtractUrl,
        String openLibraryPlaceSuffix, Set<String> commonNameWords) {

    public Region {
        commonNameWords = commonNameWords == null ? Set.of() : Set.copyOf(commonNameWords);
    }

    /**
     * The address of the latest extract, for work that cannot be done without one.
     *
     * @throws IllegalArgumentException if the region has none; the message names the missing setting
     */
    public URI requiredOsmExtractUrl() {
        if (osmExtractUrl == null) {
            throw new IllegalArgumentException(
                    "Region '%1$s' has no OpenStreetMap extract. Set curiosity.regions.%1$s.osm-extract-url"
                            .formatted(code));
        }
        return osmExtractUrl;
    }

    /**
     * The place suffix, for work that cannot be done without one.
     *
     * @throws IllegalArgumentException if the region has none, or a blank one, which is what a setting without a
     *                                  value gives; the message names the missing setting
     */
    public String requiredOpenLibraryPlaceSuffix() {
        if (openLibraryPlaceSuffix == null || openLibraryPlaceSuffix.isBlank()) {
            throw new IllegalArgumentException(
                    ("Region '%1$s' has no Open Library place suffix. "
                            + "Set curiosity.regions.%1$s.open-library-place-suffix").formatted(code));
        }
        return openLibraryPlaceSuffix;
    }
}
