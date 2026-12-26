package com.curiosityengine.pipeline.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import org.junit.jupiter.api.Test;

class RegionTest {

    private static final BoundingBox BOUNDS = new BoundingBox(10, 10, 11, 11);

    @Test
    void commonNameWordsAreEmptyIfNotSet() {
        assertThat(new Region("nowhere", "Nowhere", BOUNDS, 1, null, null, null).commonNameWords()).isEmpty();
    }

    @Test
    void requiredOsmExtractUrlReturnsTheConfiguredUrl() {
        URI url = URI.create("https://example.test/somewhere-latest.osm.pbf");

        assertThat(new Region("somewhere", "Somewhere", BOUNDS, 1, url, null, null).requiredOsmExtractUrl())
                .isEqualTo(url);
    }

    @Test
    void requiredOsmExtractUrlNamesTheRegionAndTheMissingSetting() {
        Region region = new Region("nowhere", "Nowhere", BOUNDS, 1, null, null, null);

        assertThatThrownBy(region::requiredOsmExtractUrl)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nowhere")
                .hasMessageContaining("osm-extract-url");
    }

    @Test
    void requiredOpenLibraryPlaceSuffixReturnsTheConfiguredSuffix() {
        Region region = new Region("somewhere", "Somewhere", BOUNDS, 1, null, "(wash.)", null);

        assertThat(region.requiredOpenLibraryPlaceSuffix()).isEqualTo("(wash.)");
    }

    /** A setting without a value arrives as an empty text, not as null. */
    @Test
    void requiredOpenLibraryPlaceSuffixRejectsAMissingOrBlankOne() {
        for (String suffix : new String[] {null, "", "  "}) {
            Region region = new Region("nowhere", "Nowhere", BOUNDS, 1, null, suffix, null);

            assertThatThrownBy(region::requiredOpenLibraryPlaceSuffix).as("suffix '%s'", suffix)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("curiosity.regions.nowhere.open-library-place-suffix");
        }
    }
}
