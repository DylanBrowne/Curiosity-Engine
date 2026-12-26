package com.curiosityengine.pipeline.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RegionCatalogTest {

    private static final URI EXTRACT = URI.create("https://example.test/washington-latest.osm.pbf");

    private final RegionCatalog catalog = new RegionCatalog(new RegionProperties(Map.of(
            "puget-sound", new RegionProperties.RegionConfig(
                    "Puget Sound, WA", new BoundingBox(46.90, -123.30, 48.45, -121.80), 0.25, EXTRACT, "(wash.)",
                    Set.of("seattle")))));

    @Test
    void returnsConfiguredRegion() {
        Region region = catalog.get("puget-sound");

        assertThat(region.code()).isEqualTo("puget-sound");
        assertThat(region.displayName()).isEqualTo("Puget Sound, WA");
        assertThat(region.bounds()).isEqualTo(new BoundingBox(46.90, -123.30, 48.45, -121.80));
        assertThat(region.tileDegrees()).isEqualTo(0.25);
        assertThat(region.osmExtractUrl()).isEqualTo(EXTRACT);
        assertThat(region.openLibraryPlaceSuffix()).isEqualTo("(wash.)");
        assertThat(region.commonNameWords()).containsExactly("seattle");
    }

    @Test
    void unknownRegionListsKnownCodes() {
        assertThatThrownBy(() -> catalog.get("atlantis"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("atlantis")
                .hasMessageContaining("puget-sound");
    }
}
